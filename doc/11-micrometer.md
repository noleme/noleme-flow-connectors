# Metrics with Micrometer

`noleme-flow-connect-micrometer` tells a [Micrometer](https://micrometer.io) registry what the runs of a flow do: how long they take, what fails, what waits, and what is held in memory.
From there, the registry gives it to Prometheus, Datadog, or whichever system you use.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-micrometer</artifactId>
    <version>0.10</version>
</dependency>
```

`FlowMetrics` is the only class of this library, and it is an option of the runtime:

```java
static FlowRuntime parallel(MeterRegistry registry, Node invoices)
{
    var options = ParallelOptions.of(Concurrency.of(16)).withListener(FlowMetrics.of(registry, "invoices"));

    return Flow.createParallel(options, invoices);
}
```

It works the same way with a pipeline:

```java
static FlowRuntime pipeline(MeterRegistry registry, Node invoices)
{
    var options = new PipelineOptions().withListener(FlowMetrics.of(registry, "invoices"));

    return Flow.createPipeline(options, invoices);
}
```

`"invoices"` is the `flow` tag that every metric has, as an application typically runs several flows.
Runs with the same registry and the same `flow` add up, even if each of them has its own `FlowMetrics`.

## Naming Steps

Nothing changes in the flow itself, except that steps need a name to have metrics of their own:

```java
record Invoice(Order order, long price) {}

static Node invoices(Path orders, Transformer<Order, Invoice> price, Loader<Invoice> save)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream) // it has no name, so no metrics of its own
        .stream(FlowJson.values(Order.class)).setMaxParallelism(8).name("orders")
        .pipe(price).name("price").nonFatal()
        .sink(save).name("save")
    ;
}
```

The `step` tag is:

* the name given with `name("price")`
* otherwise the name of its class, if you gave an instance of one rather than a lambda, e.g. `PriceTransformer`
* in a slice, the same with the path of the slice before it, e.g. `quote#2/price`
* for the sides of a join with a window, the name of the join and the side, e.g. `paid/key` and `paid/other key`

Lambdas and method references have no name, and neither do most of the steps of these connectors, as `FlowJson.parse(...)` or `FlowS3.read(...)` return lambdas.
A step without a name is only counted in `noleme.flow.wait`, which is about all the steps of a flow.

Steps with the same name add up.

> 💡 Name what you alert on: a name you chose stays the same when the code around it changes.

> 🚨 There are two limits with slices. Their number depends on their order in the flow, so adding one can turn `quote#1` into `quote#2`. And the steps inside of the slices of these connectors have no name, e.g. a topic that is read with `KafkaReadTopic` has no lag: write its steps in your flow if you need it, as [below](#is-it-keeping-up).

## Metrics

| metric | type | tags, along with `flow` | |
|---|---|---|---|
| `noleme.flow.run` | timer | `error` | how long runs took |
| `noleme.flow.step` | timer | `step`, `outcome`, `error` | how long steps ran, once per item in a stream |
| `noleme.flow.generator` | timer | `step`, `outcome`, `error` | how long generators took to answer, with an item or without one |
| `noleme.flow.wait` | timer | | how long steps that were ready had to wait, typically because as many as the `Concurrency` allows were running already ; there is none for a pipeline |
| `noleme.flow.items` | gauge | `step`, `state` | the items of a stream that are `running`, or `waiting` for another stream or for an item with the same key |
| `noleme.flow.lag` | gauge, in seconds | `step` | how far a stream is behind the clock |
| `noleme.flow.items.missed` | counter | `step`, `reason` | the items that a window left out, see [below](#is-anything-lost) |
| `noleme.flow.values` | gauge | `step` | how many of the values that a step gave are held in memory, for the steps that still need them |

`error` is the simple name of the exception's class, or `none`.
`outcome` is one of:

* `completed`
* `interrupted`, for `interruptIf`, or for a failure that `nonFatal` absorbed, in which case `error` tells which one ; for a generator, it had nothing to give this time
* `failed`, which makes the run fail
* `ended`, for a generator whose stream is over

Timers also count, so this is how many times each step completed, was interrupted or failed:

```promql
sum by (step, outcome) (noleme_flow_step_seconds_count{flow="invoices"})
```

A failure that isn't the one of a step, e.g. closing a connection, only shows on `noleme.flow.run`.

## Which Question Each One Answers

The queries below are for Prometheus, which has its own way of writing names, e.g. `noleme_flow_step_seconds_sum`.

### Why Is It Slow?

This query tells how many times each step was running at once, on average.
The step with the highest value is where most of the time goes, and the one to look at first:

```promql
sum by (step) (rate(noleme_flow_step_seconds_sum{flow="invoices"}[1m]))
```

Divide it by the rate of `noleme_flow_step_seconds_count` to get the time a step takes for one item.

`noleme.flow.generator` is the time spent waiting for the source.
When its rate is close to 0, the source is fast enough and the flow is what is slow.

### Would More Parallelism Help?

* if `noleme.flow.wait` is high, there are steps that could run but aren't allowed to yet: raise the `Concurrency` of the runtime
* if it isn't, and as many items are `running` as `setMaxParallelism` allows, raise the latter
* if a few items are `running` and a lot of them are `waiting`, neither will help: they wait for an item with the same key, or for another stream

### What Fails?

```promql
sum by (step, error) (rate(noleme_flow_step_seconds_count{flow="invoices", error!="none"}[5m]))
```

This includes what `nonFatal` absorbs, which is otherwise easy to miss as the run succeeds.

### Is It Keeping Up?

This one is for streams that go through a [window](https://github.com/noleme/noleme-flow/blob/master/doc/09-time-and-windows.md).
Here are the orders and payments of the [Kafka page](/doc/04-kafka.md#time-and-joins), with names:

```java
static Node paidOrders(Extractor<KafkaReader> kafka, Loader<Paid> save)
{
    var lateness = Watermarks.bounded(Duration.ofSeconds(10)).idleAfter(Duration.ofMinutes(1));
    var reader = Flow.open(kafka);

    var payments = reader
        .stream(FlowKafka.read("payments")).setMaxParallelism(16).name("payments")
        .timed(FlowKafka.time(), lateness)
        .pipe(ConsumerRecord::value)
        .pipe(FlowJson.parseBytes(Payment.class))
    ;
    return reader
        .stream(FlowKafka.read("orders")).setMaxParallelism(16).name("orders") // its lag, and the orders that come late
        .timed(FlowKafka.time(), lateness)
        .pipe(ConsumerRecord::value)
        .pipe(FlowJson.parseBytes(Order.class))
        .join(Window.after(Duration.ofMinutes(10), payments).on(Order::id, Payment::order), Paid::new).name("paid") // what is unmatched, or dropped
        .sink(save).name("save")
    ;
}
```

`noleme.flow.lag` is the difference between the clock and the time that the stream has reached.
It includes the lateness that `Watermarks` allows, 10 seconds here, and it should remain flat.

A few things to know about it:

* it has no value (`NaN`) between runs, before the first item, or once the stream is over: alert on the absence of runs separately
* a stream that has nothing new doesn't progress, so its lag grows, even if there is nothing to catch up with
* a stream that doesn't go through a window has none, even with `timed`

### Is Anything Lost?

`noleme.flow.items.missed` counts items as they are missed, with a `reason`:

| `reason` | | `step` |
|---|---|---|
| `late` | the item came after its stream was past its time | the stream, `orders` or `payments` |
| `unmatched` | it left its window without a match | the side of the join, `paid/key` for orders and `paid/other key` for payments |
| `dropped` | another stream stopped before the item got what it waits for, e.g. `readAvailable` has read everything ; the next run gets it again | the side of the join, as for `unmatched`, or the step where the item waits |

> 🚨 The join needs a name for its `unmatched` and `dropped` items to be counted.

A run that fails or is interrupted doesn't count what it had in progress.

### Will It Run Out of Memory?

`noleme.flow.values` is the number of values held for a later step, a window or an accumulation.
For an endless flow, it goes up to what its windows hold and stays there.
If it never stops growing, a window is probably too long.

## Settings

There are none, as Micrometer already has what is needed: `commonTags` for adding tags to every metric, and `MeterFilter` for renaming, removing or configuring some of them.

As an example, percentiles need histograms, which are off by default:

```java
static void histograms(MeterRegistry registry)
{
    registry.config().meterFilter(new MeterFilter()
    {
        @Override
        public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config)
        {
            if (!id.getName().equals("noleme.flow.step"))
                return config;
            return DistributionStatisticConfig.builder().percentilesHistogram(true).build().merge(config);
        }
    });
}
```

> 💡 Filters only apply to the metrics that come after them, set them up before the first run.

Metrics cost around a tenth of a microsecond per step and per item, which only matters for steps that do next to nothing.
