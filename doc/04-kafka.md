# Kafka

`noleme-flow-connect-kafka` reads Kafka topics as streams, and sends records.
It makes sure that a record is only committed once your flow is done with it, that records come in the order of their times, and that several instances of a flow can share the work.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-kafka</artifactId>
    <version>0.10</version>
</dependency>
```

## Steps

| step | from → to | |
|---|---|---|
| `FlowKafka.connect(settings, properties)` | `Extractor<KafkaReader>` | a reader, to be opened by your flow |
| `FlowKafka.share(settings, properties, topics...)` | `Extractor<KafkaReader>` | same, for several instances that [share the work](#several-instances) |
| `FlowKafka.read(topic)` | `KafkaReader → Generator<ConsumerRecord>` | endless |
| `FlowKafka.readAvailable(topic)` | `KafkaReader → Generator<ConsumerRecord>` | stops once there is nothing more to read |
| `FlowKafka.withClock(read)` | same as `read` | also gives [the time](#time-and-joins) while nothing comes, for windows and joins on a quiet topic |
| `FlowKafka.time()` | `ConsumerRecord → Instant` | for `timed` |
| `FlowKafka.key()` | `ConsumerRecord → Object` | for `setMaxParallelism(n, key)`, which keeps records with the same key in order |
| `FlowKafka.send(producer)` | `Loader<ProducerRecord>` | waits until the brokers have the record |
| `FlowKafka.sendAll(producer)` | `Loader<Collection<ProducerRecord>>` | waits once for all of them, a lot faster |
| `FlowKafka.refuse(producer, topic)` | `Loader<DeadLetter<ConsumerRecord>>` | sends what a step fails on to another topic |

Records are made of bytes in both directions, decoding them is up to a step of your flow.
That way, a record that can't be decoded is an item that fails, instead of a stream that does.

## Reading a Topic

First, a reader:

```java
static Extractor<KafkaReader> connect()
{
    return FlowKafka.connect(Map.of(
        "bootstrap.servers", "localhost:9092",
        "group.id", "totals"
    ), KafkaProperties.of(Duration.ofSeconds(15))); // how long the others wait for a partition that has nothing: ZERO without joins nor windows
}
```

The settings are those of the Kafka client. A `group.id` is required, as this is what a run uses to know where the previous one stopped.

> 💡 The duration is `idleAfter`. It is only useful with joins and windows, for which [the order of records](#the-order-of-records) matters. If you use neither, `Duration.ZERO` is what you want.

`KafkaProperties` also has what a reader does otherwise, such as how often it commits: see [Settings](#settings).

From there, a flow opens the reader and streams a topic:

```java
static Node topicToTopic(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
{
    return Flow.open(kafka).stream(FlowKafka.read("orders")).setMaxParallelism(64, FlowKafka.key()) // in order for a customer
        .pipe(ConsumerRecord::value)
        .pipe(FlowJson.parseBytes(Order.class))
        .interruptIf(order -> order.amount() < 1_000)
        .pipe(order -> new ProducerRecord<>("large-orders", bytes(order.customer()), bytes(order.id())))
        .sink(FlowKafka.send(producer)) // an order is committed once this is done
    ;
}
```

A few things to know about it:

* a record is committed once your flow is done with it and with the ones before it in its partition, however many are handled at once
* if the run stops, the next one reads again what wasn't done: a record can be handled twice, so this has to be harmless, e.g. by replacing a row rather than adding one
* all the topics of a run share a single consumer, and are committed together
* a new partition is found within 10 seconds, and read from its start

A service that stops has to end its flow first, or what is in progress is cut, and handled again by the next one:

```java
static AutoCloseable service(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
{
    var run = Flow.createParallel(Concurrency.of(16), topicToTopic(kafka, producer)).start();
    return () -> run.end(Duration.ofSeconds(20)); // what isn't done by then is interrupted, and read again at the next start
}
```

Close it in a shutdown hook, or wherever your framework tells that it stops. Nothing more is read from then on, and what was read is done and committed.

`readAvailable` is for a job that is started from time to time, and stops once it has read everything:

```java
static Recipient<Path> everyNight(Extractor<KafkaReader> kafka, Path target)
{
    var file = Flow.open(() -> new PendingFile(target));

    /* It stops once there is nothing more to read, and the next run goes on from there */
    var written = Flow.open(kafka).stream(FlowKafka.readAvailable("orders"))
        .pipe(ConsumerRecord::value)
        .join(file, (order, out) -> out.appendLine(order))
        .accumulate(Collection::size)
    ;
    return file.waitFor(written).pipe(PendingFile::commit).collect();
}
```

Avro, or any other format, is a matter of using its library in a step:

```java
static Node avro(Extractor<KafkaReader> kafka, Schema schema, Loader<GenericRecord> save)
{
    return Flow.open(kafka).stream(FlowKafka.read("measures")).setMaxParallelism(16)
        .pipe(ConsumerRecord::value)
        /* Avro itself: a reader isn't thread-safe, so each item has its own */
        .pipe(value -> new GenericDatumReader<GenericRecord>(schema).read(null, DecoderFactory.get().binaryDecoder(value, null)))
        .sink(save)
    ;
}
```

## Records That Can't Be Read

By default, a record that can't be decoded fails the run, and the next run fails on it again.
The usual way out is to send these to a topic of their own:

```java
static Node refusedRecords(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer, Loader<Order> save)
{
    var parse = FlowJson.parseBytes(Order.class);

    return Flow.open(kafka).stream(FlowKafka.read("orders")).setMaxParallelism(64)
        /* A record that can't be read goes to another topic, and the stream goes on */
        .pipe(record -> parse.transform(record.value())).nonFatal(FlowKafka.refuse(producer, "orders-refused"))
        .sink(save) // a failure here isn't about the record: it stops the run, and nothing is lost
    ;
}
```

They are sent as they came, along with a `refused-because` header.
To send only some of the failures there, `refuse` also ends [a branch](https://github.com/noleme/noleme-flow/blob/master/doc/03-control-flow-interruption.md#onerror-experimental): `orders.failures(JacksonException.class).sink(FlowKafka.refuse(…))`.

## Sending

`send` waits for the brokers, and fails if they refuse the record.
One after the other, that is around 150 records per second: either raise `setMaxParallelism`, or send them in batches.

```java
static Node fileToTopic(Path orders, Producer<byte[], byte[]> producer)
{
    var lines = FlowText.lines();

    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .stream(in -> BatchGenerator.of(lines.transform(in), 1_000))
        .pipe(batch -> batch.stream().map(line -> new ProducerRecord<byte[], byte[]>("orders", bytes(line))).toList())
        .sink(FlowKafka.sendAll(producer))
    ;
}
```

If one of a batch is refused the step fails, but the others may have been sent.

## Time and Joins

Kafka records have a time, which is all that [windows](https://github.com/noleme/noleme-flow/blob/master/doc/09-time-and-windows.md) need.
Totals per minute look like this:

```java
record Total(Instant minute, String customer, long amount) {}

static Node totalsPerMinute(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
{
    return Flow.open(kafka).stream(FlowKafka.withClock(FlowKafka.read("orders"))) // a minute ends even if no order comes after it
        .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofSeconds(10)).idleAfter(Duration.ofMinutes(1)))
        .interruptIf(FlowKafka.isTime())
        .pipe(ConsumerRecord::value)
        .pipe(FlowJson.parseBytes(Order.class))
        .accumulate(Window.tumbling(Duration.ofMinutes(1)), (minute, orders) -> CommonsSamples.totals(orders).entrySet().stream()
            .map(total -> new Total(minute, total.getKey(), total.getValue()))
            .map(total -> new ProducerRecord<>("totals", bytes(total.customer() + "@" + minute), bytes("" + total.amount())))
            .toList()
        )
        .sink(FlowKafka.sendAll(producer)) // the minute's orders are committed once this is done
    ;
}
```

A window ends when something later comes. On a quiet topic that can take a while, and a join waits in the same way.
With `withClock`, the time goes on without records, once the brokers have confirmed that nothing is left to read. It comes as records that only have a time, for `timed`: `interruptIf(FlowKafka.isTime())` leaves them out right after it.
While a broker is down the time doesn't go on, so what was sent meanwhile isn't late.

> 🚨 If the flow stops and starts again, a minute can come a second time with only some of its orders. The first result is the complete one, so this is the one to keep.

Joining two topics is where things usually get complicated.
Here, orders wait for their payment for up to ten minutes:

```java
record Payment(String order, long amount) {}

record Paid(Order order, Payment payment) {}

static <T> Slice<FlowOut<KafkaReader>, FlowOut<T>> topic(String name, Class<T> type)
{
    return Slice.of(name, kafka -> kafka.stream(FlowKafka.read(name)).setMaxParallelism(16)
        .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofSeconds(10)).idleAfter(Duration.ofMinutes(1)))
        .pipe(ConsumerRecord::value)
        .pipe(FlowJson.parseBytes(type))
    );
}
```

```java
static Node paidOrders(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
{
    var reader = Flow.open(kafka); // one consumer for both topics, and one commit
    var orders = reader.pipe(topic("orders", Order.class));
    var payments = reader.pipe(topic("payments", Payment.class));

    return orders
        .join(Window.after(Duration.ofMinutes(10), payments).on(Order::id, Payment::order), Paid::new)
        .interruptIf(paid -> paid.payment().amount() < paid.order().amount())
        .pipe(paid -> new ProducerRecord<>("paid-orders", bytes(paid.order().customer()), bytes(paid.order().id())))
        .sink(FlowKafka.send(producer))
    ;
}
```

A join can also look for the last value known at the time of an item, e.g. the discount of a customer:

```java
record Price(String customer, double discount) {}

static Node discounted(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
{
    var reader = Flow.open(kafka);
    var orders = reader.pipe(topic("orders", Order.class));
    var prices = reader.pipe(topic("prices", Price.class));

    return orders
        /* The customer's last price at the time of the order, if there is one */
        .join(Window.before(Duration.ofDays(1), prices).latest().on(Order::customer, Price::customer), (order, price) ->
            order.amount() * (1 - price.map(Price::discount).orElse(0.0))
        )
        .pipe(amount -> new ProducerRecord<byte[], byte[]>("discounted", bytes("" + amount)))
        .sink(FlowKafka.send(producer))
    ;
}
```

### The Order of Records

Kafka only orders records inside of a partition.
When a topic has several of them, the reader merges them by time: the oldest record always goes first.
Without this, a flow that has days of records to catch up with could read a partition days ahead of another one, and joins would miss most of their matches.

When a partition has nothing new, it may be that nothing happened, or that its producer or its broker is late and older records are about to come.
The reader can't tell, so it waits for `idleAfter` before it goes on with the other partitions:

* if it is too short, the records of the late one come too late for their join or their window
* if it is too long, the flow is slower to react: when a partition is often empty, the records of the others can wait for up to that long

Set it to the longest pause you want to tolerate, including the time it takes to replace a broker.
`Watermarks` have an `idleAfter` too, which does the same between two topics: it has to be longer than this one.

> 🚨 If a single record is more than a minute (`farAhead`) ahead of the ones around it, the reader assumes that its time is wrong, and doesn't use it to order the others. Your flow still has to leave that record out before `timed`, or it will make the ones that follow late.

## Several Instances

With `connect`, a run reads every partition of its topics.
Two runs of the same flow would both read everything, and overwrite each other's commits.

`share` makes several instances of a flow share the partitions instead, and nothing else changes in the flow:

```java
static Extractor<KafkaReader> share()
{
    return FlowKafka.share(Map.of(
        "bootstrap.servers", "localhost:9092",
        "group.id", "totals"
    ), KafkaProperties.of(Duration.ofSeconds(15)), "orders", "payments"); // the topics that they share
}
```

When an instance comes or goes, the others finish what they have in progress, commit it, and go on with the partitions they have been given.
Some records are handled twice around that time.

There are a few constraints:

* topics that are joined need the same number of partitions, and their records the same keys, so that an instance gets both sides of a match
* the totals of an instance are only about its own partitions: save them with the partition as a part of their key, or instances will overwrite each other's
* a shared topic can't be joined with a topic that is read with `connect`, except for getting its last value with [`Window.soFar`](https://github.com/noleme/noleme-flow/blob/master/doc/05-streams-parallelism.md#sofar)
* `readAvailable` can't be used with it, only `read`

## Slices

| slice | from → to | |
|---|---|---|
| `KafkaReadTopic(records, parse, watermarks, maxParallelism)` | `KafkaReader → T` | the values of a topic with the time of their record, ready for windows, which end even if the topic is quiet |
| `KafkaStreamAvailable(kafka, topic)` | `Void → byte[]` | the values that a topic holds when the run starts, read as a `KafkaTopic` tells |
| `KafkaStreamTopic(kafka, topic)` | `Void → byte[]` | the same, until the run is stopped |

Along with [`CommonsWriteWindows`](/doc/02-commons.md#slices), `KafkaReadTopic` turns an endless topic into an object per hour:

```java
static Node topicToBucket(Extractor<KafkaReader> kafka, S3Client s3)
{
    var lateness = Watermarks.bounded(Duration.ofMinutes(1)).idleAfter(Duration.ofMinutes(5));

    return Flow.open(kafka)
        .pipe(new KafkaReadTopic<>(FlowKafka.read("orders"), FlowJson.parseBytes(Order.class), lateness, 16))
        .pipe(new CommonsWriteWindows<>(
            Duration.ofHours(1),
            orders -> FlowGzip.compress().transform(FlowJson.write().transform(orders)),
            hour -> new S3Location("orders", hour + ".json.gz"),
            FlowS3.writeIfAbsent(s3)
        ))
    ;
}
```

## In a File

The module of [flow files](13-flow-files.md) is [`kafka`](16-all-steps.md#kafka). This is an endless topic that becomes an object per hour, as above:

```yaml
connections:
  events:
    type: kafka
    config:
      servers: broker-1.example.com:9092,broker-2.example.com:9092
      tls: true
      login: { user: lake, password: { secret: KAFKA_PASSWORD }, mechanism: SCRAM_SHA_512 }
  store: { type: s3, config: { region: eu-west-3 } }

steps:
  records: { type: kafka.read, config: { topic: orders, group: orders-to-lake } }
  orders:  { type: commons.from-json, in: records, nonFatal: true }
  hours:   { type: flow.per-period, in: orders, config: { every: PT1H } }
  lines:   { type: commons.json-lines, in: hours.items }
  packed:  { type: commons.gzip, in: lines }
  target:  { type: s3.under, in: hours.start, config: { bucket: lake, path: "orders/{}.jsonl.gz" } }
  written: { type: s3.write, in: [packed, target], config: { ifAbsent: true } }
```

* `kafka.read` goes on until the run is stopped. `kafka.available` gives what the topic holds when the run starts, for a flow that is run from time to time.
* What a run has done is remembered for its `group`, and the next one goes on from there. Give each flow its own.
* `start` is for a group that has read nothing yet: from the oldest records, or with `LATEST`, from those to come.
* An hour ends even if nothing comes after it. `late` is how long to wait for the records of an hour that is over, a minute by default.
* `nonFatal` leaves out what isn't JSON. Otherwise the run fails, and so does the next one. To keep it, [send it to another topic](13-flow-files.md#when-a-step-fails).

A flow in a file reads all the partitions of a topic. To [share them](#several-instances) between several instances, write it in Java.

A [`kafka` connection](16-all-steps.md#connections-of-kafka) can sign in with a user and a password (`PLAIN` or `SCRAM`), or with a certificate. There is no OAuth, Kerberos or AWS IAM. From Java, with your own settings for Kafka's client, `FlowKafka.connect` takes any of them.

From Java, the connection is the record `KafkaCluster`, and each step is a class, such as `KafkaSendItem`: see [Steps by Name](01-principles.md#steps-by-name).

## Settings

`KafkaProperties.of(idleAfter)` has the usual ones. These are the ones that a flow may need to change, with the constructor:

| `KafkaProperties` | default | |
|---|---|---|
| `idleAfter` | 1 s | how long a partition can have nothing new before the others go on without it: see [The Order of Records](#the-order-of-records) |
| `kept` | 1,000 | how many records of a partition can wait in memory. `connect` uses twice the `max.poll.records` of the client |
| `farAhead` | 1 min | how far ahead of the others the time of a record has to be to look wrong |
| `giveUpAfter` | 1 min | how long to wait for a partition that doesn't answer, before going on without it |
| `betweenCommits` | 0.1 s | how often what is done is committed |
| `betweenTimes` | 1 s | how often `withClock` tells the time while nothing comes |
| `drain` | 2 min | with `share`, how long to finish what is in progress when the partitions are dealt again. Keep it under the `max.poll.interval.ms` of the client |

The others are how often it asks the brokers for something, and how long it waits for their answers. Their Javadoc describes them.

## What Can Go Wrong

| | |
|---|---|
| no broker answers when the flow starts | the run fails after 60 seconds |
| a record can't be decoded | the run fails, and so does the next one, unless the record is [put aside](#records-that-cant-be-read) |
| a later step fails | the run fails, and the next one reads again what wasn't done |
| the brokers refuse a record, or don't answer | `send` fails after the client's own retries, 2 minutes by default |
| a broker goes away while reading | the topics that have a partition on it wait for another broker to take over, for up to a minute (`giveUpAfter`), then go on without that partition and log it |
| a commit fails because a broker is unavailable for a moment | the next commit makes up for it ; with `connect`, the run fails if it was the last one |
| the process is killed | records that were done but not committed yet are done twice |
| a topic has nothing new for a week | nothing bad: brokers forget what a group has committed after a while, a week by default, so the reader commits it again every hour |
