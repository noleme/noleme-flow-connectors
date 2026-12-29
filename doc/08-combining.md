# Combining Connectors

The connectors don't know about each other, a flow is what brings them together.
This page is a list of examples which involve several of them.

## From a Bucket to a Database

Objects are streamed, then the values of each one, in batches:

```java
static Node bucketToDatabase(S3Client s3, DataSource database)
{
    var json = FlowJson.values(Order.class);

    return Flow.from(() -> S3Location.of("s3://orders/2026/12/"))
        .stream(FlowS3.list(s3)).setMaxParallelism(4)
        .pipe(S3Entry::location)
        .open(FlowS3.read(s3))
        .open(FlowGzip.decompress())
        .stream(in -> BatchGenerator.of(json.transform(in), 500))
        .sink(FlowJdbc.writeAll(database, SAVE, (statement, order) -> {
            statement.setString(1, order.id());
            statement.setString(2, order.customer());
            statement.setLong(3, order.amount());
            statement.setString(4, order.at().toString());
        }))
    ;
}
```

There are two streams here, one inside of the other: four objects are read at once, and each of them is written in transactions of 500 rows.

## From a Database to a Bucket

The rows go through a compressed file, then to a single object:

```java
static Recipient<S3Location> databaseToBucket(DataSource database, Path scratch, S3Client s3)
{
    var file = Flow.open(() -> new PendingFile(scratch.resolve("orders.jsonl.gz"), GZIPOutputStream::new));

    var written = Flow.open(database::getConnection)
        .open(FlowJdbc.query("select * from orders"))
        .stream(FlowJdbc.rows(JdbcSamples::order)).setMaxParallelism(4)
        .pipe(FlowJson.write())
        .join(file, (order, out) -> out.appendLine(order))
        .accumulate(Collection::size)
    ;
    return file.waitFor(written)
        .open(PendingFile::read)
        .join(Flow.from(() -> S3Location.of("s3://exports/orders.jsonl.gz")), FlowS3.writeStream(s3))
        .collect()
    ;
}
```

Which can be shortened with a slice:

```java
static Recipient<S3Location> tableToObject(DataSource database, Path scratch, S3Client s3)
{
    return Flow.open(database::getConnection)
        .open(FlowJdbc.query("select * from orders"))
        .stream(FlowJdbc.rows(JdbcSamples::order)).setMaxParallelism(4)
        .pipe(FlowJson.write())
        .pipe(new S3WriteLinesToObject(s3, scratch, Flow.from(() -> S3Location.of("s3://exports/orders.jsonl.gz")), GZIPOutputStream::new))
        .collect()
    ;
}
```

## Keeping What an API Returned

Storing a response as it came before doing anything with it makes it possible to start again from there, without asking the API again:

```java
static Recipient<S3Location> keepTheResponse(HttpClient client, URI csv, S3Client s3)
{
    var raw = Flow.from(() -> csv)
        .open(FlowHttp.get(client))
        .join(Flow.from(() -> S3Location.of("s3://raw/orders.csv")), FlowS3.writeStream(s3))
    ;
    return raw // a later run can start from here, without asking the API again
        .open(FlowS3.read(s3))
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        .pipe(table -> table.summarize("amount", sum).by("customer"))
        .pipe(sums -> Table.create(sums.column("customer"), sums.doubleColumn("Sum [amount]").asLongColumn().setName("total")))
        .pipe(FlowTablesaw.writeCsv())
        .join(Flow.from(() -> S3Location.of("s3://reports/orders.csv")), FlowS3.write(s3))
        .collect()
    ;
}
```

## An Endless Topic into Objects

An object per hour, whose records are committed once it is written:

```java
record Hour(Instant start, Collection<Order> orders) {}

static Node topicToBucket(Extractor<KafkaReader> kafka, S3Client s3)
{
    var hours = Flow.open(kafka).stream(FlowKafka.read("orders")).setMaxParallelism(16)
        .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofMinutes(1)).idleAfter(Duration.ofMinutes(5)))
        .pipe(ConsumerRecord::value)
        .pipe(FlowJson.parseBytes(Order.class))
        .accumulate(Window.tumbling(Duration.ofHours(1)), Hour::new)
    ;
    /* The records of an hour are committed once its object is written */
    return hours
        .pipe(Hour::orders)
        .pipe(FlowJson.write())
        .pipe(FlowGzip.compress())
        .join(hours.pipe(hour -> new S3Location("orders", hour.start() + ".json.gz")), FlowS3.writeIfAbsent(s3))
    ;
}
```

`writeIfAbsent` matters here.
If the flow stops, it reads again the records that weren't committed when it restarts, and an hour could come a second time with only some of its orders. The first object is the complete one.

The same as a job that is started every ten minutes instead, and writes a report for each hour that is over:

```java
static Node hourlyTables(Extractor<KafkaReader> kafka, S3Client s3)
{
    record Report(Instant hour, Table orders) {}

    /* Started every ten minutes: the hours that are over are written, the current one is left to a next run */
    var hours = Flow.open(kafka).stream(FlowKafka.readAvailable("orders")).setMaxParallelism(16)
        .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofMinutes(1)))
        .pipe(ConsumerRecord::value)
        .pipe(FlowJson.parseBytes(Order.class))
        .accumulate(Window.tumbling(Duration.ofHours(1)), (hour, orders) -> new Report(hour, Table.create(
            StringColumn.create("customer", orders.stream().map(Order::customer)),
            LongColumn.create("amount", orders.stream().mapToLong(Order::amount))
        )))
    ;
    return hours
        .pipe(Report::orders)
        .pipe(orders -> orders.summarize("amount", sum, max).by("customer"))
        .pipe(sums -> Table.create(
            sums.column("customer"),
            sums.doubleColumn("Sum [amount]").asLongColumn().setName("total"),
            sums.doubleColumn("Max [amount]").asLongColumn().setName("largest")
        ))
        .pipe(FlowTablesaw.writeCsv())
        .join(hours.pipe(report -> new S3Location("reports", report.hour() + ".csv")), FlowS3.writeIfAbsent(s3))
    ;
}
```

## A Website Read by an Agent

When the pages of a site all look the same, [CSS selectors](17-crawl.md#steps) are all it takes to read them. When they don't, an [agent](19-agent.md) can find the same fields in each:

```java
static Recipient<Path> jobs(URI site, Agent agent, Path target)
{
    var task = AgentTask.of("This is a page of a company's website. Find the job that it offers.");
    var fields = List.of(
        AgentField.of("title", Type.TEXT, "The name of the job, if the page is about a single one"),
        AgentField.of("city", Type.TEXT, "Where the job is"),
        AgentField.of("salary", Type.INTEGER, "The yearly salary, in euros")
    );
    return Flow.from(() -> site)
        .stream(FlowCrawl.follow(CrawlProperties.of("job-watch/1.0"), CrawlLimits.DEFAULT, link -> link.getPath().startsWith("/jobs/"))).setMaxParallelism(4)
        .pipe(page -> page.document().text())
        .pipe(FlowAgent.extract(agent, task, fields)).nonFatal() // a page that the agent can't read is left out
        .interruptIf(job -> job.get("title") == null)
        .accumulate(found -> FlowDataFrame.ofMaps().transform(found))
        .pipe(FlowDataFrame.writeCsv())
        .join(Flow.from(() -> target), FlowFile.write())
        .collect()
    ;
}
```

`crawl` still reads the pages, so the agent only gets their text, and each page is a single request to the model.
Restrict the links that are followed, as here with `/jobs/`: most providers bill each page.

## Testing a Flow

The part of a flow that matters most is usually the one in the middle, and it has no reason to know where its content comes from.
Making a slice of it allows for using it with any source:

```java
static final Slice<FlowOut<InputStream>, Recipient<Integer>> LARGE_ORDERS = Slice.of("large orders", in -> in
    .stream(FlowJson.values(Order.class)).setMaxParallelism(8)
    .interruptIf(order -> order.amount() < 1_000)
    .accumulate(Collection::size)
    .collect()
);
```

```java
static List<Recipient<Integer>> sameSteps(Path file, S3Client s3, HttpClient client, URI api, byte[] content)
{
    return List.of(
        Flow.from(() -> file).open(Files::newInputStream).sink(LARGE_ORDERS),
        Flow.from(() -> S3Location.of("s3://orders/today.json")).open(FlowS3.read(s3)).sink(LARGE_ORDERS),
        Flow.from(() -> api).open(FlowHttp.get(client)).sink(LARGE_ORDERS),
        Flow.<InputStream>from(() -> new ByteArrayInputStream(content)).sink(LARGE_ORDERS)
    );
}
```

The last one is what a test needs: a few bytes, and no server to set up.
