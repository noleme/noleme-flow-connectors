# Principles

The connectors are small steps for [`noleme-flow`](https://github.com/noleme/noleme-flow): reading a file, listing the objects of a bucket, parsing JSON, writing rows to a database, asking an AI agent.
A flow is a flat list of them, and looks something like this:

```java
static Recipient<S3Location> wholePrefix(S3Client s3)
{
    return Flow.from(() -> S3Location.of("s3://orders/2026/12/"))
        .stream(FlowS3.list(s3)).setMaxParallelism(8) // however many there are
        .pipe(S3Entry::location)
        .open(FlowS3.read(s3)) // each one is closed once its item is done
        .open(FlowGzip.decompress())
        .pipe(FlowJson.parse(Order[].class))
        .pipe(all -> CommonsSamples.totals(List.of(all)))
        .accumulate(CommonsSamples::merge)
        .pipe(FlowJson.write())
        .join(Flow.from(() -> S3Location.of("s3://reports/2026-12.json")), FlowS3.write(s3))
        .collect()
    ;
}
```

Each step does one thing, and doesn't know what comes before it.
As a result, the steps that decompress and parse are the same whether the content comes from S3, from a file or from an HTTP response.

The examples of this documentation all deal with the same orders, and share two functions for adding them up:

```java
public record Order(String id, String customer, long amount, Instant at) {}
```

```java
static Map<String, Long> totals(Collection<Order> orders)
{
    return orders.stream().collect(Collectors.groupingBy(Order::customer, TreeMap::new, Collectors.summingLong(Order::amount)));
}

static Map<String, Long> merge(Collection<Map<String, Long>> totals)
{
    return totals.stream()
        .flatMap(map -> map.entrySet().stream())
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, Long::sum, TreeMap::new))
    ;
}
```

## What a Step Is

Every step is a static method that returns a function, to be given to `pipe`, `open`, `stream`, `join` or `sink` where you would otherwise write a lambda.
They are in classes named after their subject: `FlowFile`, `FlowJson`, `FlowS3`, `FlowKafka`...

What a step does by default suits most flows. When something can be changed, it's in a record such as `KafkaProperties` or `CrawlProperties`, whose usual values are in `DEFAULT`. The page of each connector lists them.

A few rules hold for all of them:

* a flow says `open`, `stream`, `setMaxParallelism` or `nonFatal` itself, a step never hides them
* clients are given ready to use, e.g. an `S3Client`, an `HttpClient`, a `DataSource` or a `Producer`, and closing them is up to your program
* a write is complete or absent, a file or an object never appears half-written
* the same word means the same thing everywhere: `read`, `write`, `list`, `rows`, `parse`
* there is no step for what is one call already, e.g. `path.open(Files::newInputStream)`

> 💡 Since steps are plain functions, you can call one outside of a flow, typically in a test: `FlowJson.write().transform(order)`.

## Opening, Streaming, Joining

Three methods of `noleme-flow` come back in nearly every example of this documentation.

`open` is a `pipe` for something that has to be closed: an `InputStream`, a `Connection`, a Kafka reader.
The runtime closes it once everything that uses it is done, or once the run has failed.

> 🚨 `path.pipe(Files::newInputStream)` compiles just as well, and nothing will ever close the file.

`stream` turns one value into many: the lines of a text, the rows of a query, the objects of a prefix.
The steps that follow run for each item, and `accumulate` goes back to a single value.
What an item opens is closed with the item, so a flow can go through a million files with only a handful of them open.

`join` brings two branches together, usually something to write and where to write it:

```java
static Recipient<Path> fileToFile(Path orders, Path totals)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .open(FlowGzip.decompress())
        .pipe(FlowJson.parse(Order[].class))
        .pipe(all -> totals(List.of(all)))
        .pipe(FlowJson.write())
        .join(Flow.from(() -> totals), FlowFile.write()) // the file appears once it is complete
        .collect()
    ;
}
```

More on these in the documentation of `noleme-flow`: [opening resources](https://github.com/noleme/noleme-flow/blob/master/doc/02-dag-building.md#opening-resources), [streams](https://github.com/noleme/noleme-flow/blob/master/doc/05-streams-parallelism.md#streams), [branching and joining](https://github.com/noleme/noleme-flow/blob/master/doc/02-dag-building.md#branching-and-joining).

## How Much an Item Should Hold

The speed of a flow mostly depends on how much work is done for each item, rather than on the connectors.
On the parallel runtime, handing an item over to another thread costs about 10 µs: this is a lot compared to parsing a line, and nothing compared to an HTTP request.

| an item is | use it for | 5 million orders take |
|---|---|---|
| a single value, e.g. a line, a record | steps that wait, such as a request to an API or a database, and small data | a minute or so with the parallel runtime, a few seconds with the pipeline one |
| a batch, with [`BatchGenerator`](/doc/02-commons.md#batches) | any source ; parse in the step that follows, as several threads can do it there, while a single one makes the batches | 0.8 s |
| a chunk of the text, with [`FlowText.chunks`](/doc/02-commons.md#large-files) | large texts with one value per line | 0.17 s |

Batches are the general answer, chunks are a faster one for texts.

There is something else to keep in mind: an accumulation holds everything it is given until the stream is over.
With millions of items, reduce them before they get there, which is another thing batches and chunks are good for.

## Slices

Some assemblies come back in many flows and are easy to get wrong, e.g. writing a whole stream to a single file that should only appear if everything went well.
Each connector has a `slice` package with a few of these, as [slices](https://github.com/noleme/noleme-flow/blob/master/doc/06-flow-slices.md) that you `pipe` like any other step:

```java
static Recipient<Collection<Path>> download(S3Client s3, Path directory)
{
    return Flow.from(() -> S3Location.of("s3://backup"))
        .pipe(new S3OpenObjects(s3, 4))
        .pipe(new FilesSaveAll(directory))
        .accumulate()
        .collect()
    ;
}
```

They are only made of public steps, and short: if one doesn't quite fit, copy its `define` method in your own code and change it.

### Steps by Name

The steps of [flow files](13-flow-files.md) are classes too, in the `step` and `slice` packages of each connector. Their names start with that of their module, and their constructor takes the settings that a file has. [All the Steps](16-all-steps.md) tells which class each one is:

```java
static Recipient<DataFrame> largest(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(new DflibReadCsv(Optional.of(List.of(new DflibColumn("amount", DflibColumn.Type.INTEGER))), ','))
        .pipe(new DflibFilterRows("long(amount) >= 1000")) // where, in a file
        .pipe(new DflibGroupRows(List.of("customer"), "customer, sum(long(amount)) as total")) // aggregate
        .pipe(new DflibSortRows("long(total) desc"))
        .collect()
    ;
}
```

They are built on the functions above, and a flow can mix both: a step by name when its settings are enough, a function for the rest.
A slice that takes a function has a second constructor that only takes settings, as in `new S3MoveObjects(s3, "archive", "2026/")`.

Those that need a connection also take what it opens. A record has its settings, with the names of the secrets rather than their values:

```java
static Collection<Map<String, Object>> largestOrders(SecretResolver secrets) throws Exception
{
    var shop = new JdbcDatabase(
        "jdbc:postgresql://localhost:5432/shop", // url
        Optional.of("reader"), // user
        Optional.of(new Secret("SHOP_PASSWORD")), // password
        10, // maxConnections
        Duration.ofSeconds(30), // timeout
        Optional.empty() // initialSql
    );
    try (var database = shop.open(secrets)) {
        var rows = Flow.from(new JdbcQueryRows(database, "select * from orders order by amount desc limit 10")).accumulate().collect();
        return Flow.createPipeline(rows).run().get(rows);
    }
}
```

These records (`AgentApi`, `FilesFolder`, `HttpApi`, `JdbcDatabase`, `KafkaCluster`, `S3Store` and `WikidataProperties`), and the steps that take items of any type, such as `CommonsParseJson` or `JdbcWriteItems`, need `noleme-flow-connect-module` as a dependency. It has the steps of `flow` too, such as `FlowReadField` or `FlowEnrichItem`.

### Contents

`Contents` is what lets slices combine: a record of two nodes, a name and an open content.

* `FilesOpenAll`, `FilesOpenFolder`, `S3OpenObjects`, `ArchiveOpenFiles`, `ArchiveUnzip` and `ArchiveUntar` give one
* `FilesSaveAll`, `S3SaveObjects`, `TablesawOneTable` and `DflibOneDataFrame` take one

Any of the first goes with any of the second.
Here is a directory going into a bucket:

```java
static Recipient<Collection<S3Location>> upload(Path directory, S3Client s3)
{
    return Flow.from(() -> directory)
        .pipe(new FilesOpenAll("**", 4))
        .pipe(new S3SaveObjects(s3, S3Location.of("s3://backup")))
        .accumulate()
        .collect()
    ;
}
```

You can also make a `Contents` from any two nodes of your own:

```java
static Recipient<Collection<Path>> downloads(HttpClient client, List<URI> uris, Path directory)
{
    var each = Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(4);

    /* Any two nodes make a Contents: here, what is missing is skipped */
    return new Contents(
        each.pipe(uri -> uri.getPath().substring(1)),
        each.open(FlowHttp.get(client)).nonFatal(letter -> System.err.println("skipped: " + letter.cause().getMessage()))
    )
        .pipe(new FilesSaveAll(directory))
        .accumulate()
        .collect()
    ;
}
```

### Your Own

A slice is also the way to share a part of your own flows, for instance when the same content comes from two places:

```java
static final Slice<FlowOut<InputStream>, FlowOut<Map<String, Long>>> TOTALS = Slice.of("totals", in -> in
    .open(FlowGzip.decompress())
    .stream(FlowJson.values(Order.class))
    .accumulate(CommonsSamples::totals)
);
```

```java
static Recipient<Map<String, Long>> shared(Path yesterday, HttpClient client, URI today)
{
    var before = Flow.from(() -> yesterday).open(Files::newInputStream).pipe(TOTALS);
    var now = Flow.from(() -> today).open(FlowHttp.get(client)).pipe(TOTALS);

    return before
        .join(now, (a, b) -> merge(List.of(a, b)))
        .collect()
    ;
}
```

> 🔮 Slices are still experimental in `noleme-flow`, and as a result so are these.

## When Something Fails

By default, a step that fails makes the run fail, and the error names the line of your flow that added the step.
For a slice, it names both the line inside of the slice and the one that applied it.

In a stream, it is often preferable to leave one item out and go on with the others.
That's what [`nonFatal`](https://github.com/noleme/noleme-flow/blob/master/doc/03-control-flow-interruption.md#nonfatal) does when called right after a step: the item goes no further, and you get the value that failed along with the exception, so that it can be [put aside](/doc/02-commons.md#bad-lines).

Each page of this documentation ends with what can go wrong for that connector, and what happens then.
