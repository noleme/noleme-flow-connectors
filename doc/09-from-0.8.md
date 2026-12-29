# Migrating from 0.8

Version 0.9 requires Java 25 and `noleme-flow` 0.19, and most classes of 0.8 have no direct equivalent in it.
The tables below tell what to use instead, for each of them.

What changes everywhere:

* streams are closed by the runtime, as long as they are added with `open` instead of `pipe`
* steps are static methods, and clients are their parameters: `location.open(FlowS3.read(s3))`
* there are no `noleme-vault` modules, clients are created by your program

> 🚨 JSON names are taken as they are in the record by default: `customerId` is `customerId`, where 0.8 expected `customer_id`. As unknown names are ignored, nothing fails but the field is null. If you rely on this, give `FlowJson` a reader and a writer from a mapper that is configured with `PropertyNamingStrategies.SNAKE_CASE`.

## Libraries

| 0.8 | 0.9 |
|---|---|
| `noleme-flow-connect-commons` | same name |
| `noleme-flow-connect-http` | in `noleme-flow-connect-commons` |
| `noleme-flow-connect-aws` | `noleme-flow-connect-s3` |
| `noleme-flow-connect-kafka` | same name |
| `noleme-flow-connect-archive` | same name |
| `noleme-flow-connect-tablesaw` | same name, `noleme-flow-connect-dflib` is an alternative |
| `noleme-flow-connect-jsoup`, `noleme-flow-connect-text`, `noleme-flow-connect-etl`, `noleme-flow-connect-bitey-dataframe` | removed, see [below](#removed-libraries) |

## Commons and HTTP

| 0.8 | 0.9 |
|---|---|
| `FlowIO.streamFile`, `FileStreamer` | `path.open(Files::newInputStream)` |
| `FlowIO.streamResource`, `ResourceStreamer` | `Flow.open(() -> Main.class.getResourceAsStream("/x.json"))` |
| `FlowIO.streamFileOrResource`, `FlexibleStreamer` | removed |
| `FlowIO.listFiles`, `DirectoryScanner` | `dir.pipe(FlowFile.list("**"))` |
| `CreateDirectory` | `path.pipe(Files::createDirectories)`, which `FlowFile.write` does already |
| `FileWriteInputStream`, `FileWriteString`, `FileWriteJson` | `FlowFile.write()`, `FlowFile.writeStream()` |
| `FlowJson.jsonToInstance`, `jsonToList`, `JsonToObject`, `JsonArrayToCollection` | `FlowJson.parse(Order.class)`, or `node -> mapper.treeToValue(node, Order.class)` |
| `FlowJson.jsonStreamToInstance`, `jsonStreamToList`, `jsonStreamToObjectNode`, `jsonStreamToArrayNode`, `ParseJsonObject`, `ParseJsonArray` | `FlowJson.parse(...)` with `Order.class`, `Order[].class` or `JsonNode.class` |
| `FlowJson.instanceToJson`, `collectionToJson`, `JsonTransformers`, `JsonToInputStream`, `ObjectToJsonString` | `FlowJson.write()` ; for a tree, `mapper::valueToTree` |
| `FlowYaml`, `ParseYamlObject`, `ParseYamlArray`, `YamlToObject`, `YamlToInputStream`, `YamlTransformers`, `ObjectToYamlString` | `FlowJson.parse` and `FlowJson.write`, with a [reader or a writer for YAML](/doc/02-commons.md#other-formats) |
| `FlowStreams.timed`, `TimedProducerGenerator` | a `Generator` which returns `Next.stop()` past a deadline |
| `ProducerGenerator` | `Flow.stream(() -> () -> Next.item(produce()))` |
| `StatefulProducerGenerator` | `PageGenerator` |
| `ExtractorGenerator` | `IterableGenerator`, then a `pipe` or an `open` |
| `IteratorGenerator` | `new IterableGenerator<>(() -> iterator)` |
| `ReaderGenerator`, `BatchReaderGenerator` | `FlowText.lines()`, with [`BatchGenerator`](/doc/02-commons.md#batches) for the second one |
| `Slices.sliceOf` | `Slice.of`, in `noleme-flow` |
| `Accumulators.concat` | `lists -> lists.stream().flatMap(Collection::stream).toList()` |
| `Transformers.countPerKey`, `combinePerKey` | `Collectors.groupingBy` |
| `InputStreamToString`, `StringToInputStream`, `BufferizeInputStream` | `in.pipe(InputStream::readAllBytes)`, `new ByteArrayInputStream(bytes)`, `new BufferedInputStream(in)` |
| `SkipLine` | the header of a CSV reader, or an `interruptIf` |
| `FlowHttp.streamOverHTTP`, `BasicHttpStreamer`, `HttpStreamer`, `HttpTransformers.asURL` | `FlowHttp.get(client)`, `FlowHttp.send(client)` |

## AWS

| 0.8 | 0.9 |
|---|---|
| `S3.loadProperties`, `S3.buildS3` | `FlowS3.compatible(endpoint)`, or the builder of the SDK |
| `S3.getStream`, `FlowS3.streamObject`, `AmazonS3Streamer` | `FlowS3.read(s3)` |
| `S3.download`, `DownloadTarget` | `FlowS3.read(s3)`, then `FlowFile.writeStream()` |
| `S3.upload` | `FlowS3.write(s3)`, `FlowS3.writeStream(s3)` |
| `FlowS3.listObjects`, `AmazonS3ListKeys` | `FlowS3.list(s3)`, which goes beyond the first 1,000 objects |

## Kafka

| 0.8 | 0.9 |
|---|---|
| `KafkaConsumerGenerator` | `FlowKafka.read(topic)`, `FlowKafka.readAvailable(topic)` |
| `KafkaLoader` | `FlowKafka.send(producer)`, `FlowKafka.sendAll(producer)` |
| `Kafka.createTopic`, `KafkaTopicCreator` | `Admin.createTopics` of the Kafka client |
| `KafkaConfig`, `TopicConfig`, `KafkaModule` | the settings of the Kafka client, given to `FlowKafka.connect` |
| `AvroDeserializer`, `AvroSerializer`, `JsonDeserializer`, `AvroHelper` | [a step of the flow](/doc/04-kafka.md#reading-a-topic) |

## Archive

| 0.8 | 0.9 |
|---|---|
| `FlowArchive.unGzip`, `UnGzip`, `UnGzipDecompressor` | `FlowGzip.decompress()`, in the commons |
| `FlowArchive.unTarGzip`, `UnTarGzip`, `UnTarGzipDecompressor` | `FlowGzip.decompress()`, then `FlowArchive.untar(maxSize)` |

## Tablesaw

In these examples, `t` is the table: `.pipe(t -> t.where(...))`.
Remember that [some methods change it](/doc/06-tablesaw.md#tables-that-change).
Processors are listed without their `Processor` suffix.

| 0.8 | 0.9 |
|---|---|
| `TablesawCSVParser`, `TablesawParser` | `FlowTablesaw.readCsv(properties)`, or `FlowTablesaw.readCsv(types)` without a description |
| `TableProperties`, `ColumnProperties` | same names, see [below](#descriptions-of-tables) |
| the loaders of `TableProperties`, `MappingModule` | `FlowJson.parse(TableProperties.class)` |
| `ColumnTypes`, `ColumnDescriptor` | `ColumnType`, and the typed columns of a table, e.g. `t.longColumn("amount")` |
| `TablesawCSVWrite`, `TablesawCSVString`, `TablesawCSVInputStream` | `FlowTablesaw.writeCsv()`, then `FlowFile.write()` |
| `TablesawJSONParser` | [records, then columns](/doc/06-tablesaw.md#other-sources-and-targets) |
| `Tablesaw.where` | `t.where(...)` |
| `Criterion.whereIsEqualTo`, `whereIsIn`, `whereIsTrue`, `whereIsFalse` | `t.where(t.stringColumn("name").isEqualTo("bob"))`, `.isIn("ada", "bob")`, `t.booleanColumn("paid").isTrue()` ; they are combined with `.and(...)` |
| `Criterion.whereIsMissing`, `whereIsNotMissing`, `DropRowMissing` | `t.where(t.column("name").isMissing())`, `t.dropWhere(...)`, `Table::dropRowsWithMissingValues` |
| `Tablesaw.select`, `SelectColumn`, `RemoveColumn` | `t.selectColumns("id", "name")`, `t.rejectColumns("name")` |
| `RenameColumn`, `RenameColumnPattern`, `RenameColumnProperties` | `t.column("id").setName("order")` |
| `AddColumn`, `AddColumnFill`, `Tables.addColumnIfNotExists` | `t.addColumns(t.longColumn("amount").multiply(2).setName("twice"))` |
| `CloneColumn` | `t.addColumns(t.column("name").copy().setName("other"))` |
| `AddColumnRowIndex`, `AddColumnRowIndexProperties` | `t.insertColumn(0, IntColumn.indexColumn("index", t.rowCount(), 0))` |
| `MapColumn`, `RegexReplace`, `StringReplace`, `HexToText` | `t.replaceColumn(t.stringColumn("name").map(String::toUpperCase))` |
| `MapColumnInto`, `MapLongToString`, `ParseDate` | `t.stringColumn("at").mapInto(LocalDate::parse, DateColumn.create("at", t.rowCount()))` |
| `MapMissing`, `ModifyColumnMissing`, `FillColumn` | `t.stringColumn("name").setMissingTo("?")` |
| `ModifyRow`, `ModifyRowMissing` | `for (Row row : t) row.setLong(...)` |
| `StringConcatColumn`, `CompileColumnsToJSON` | `StringColumn.create("both", t.stream().map(row -> ...))` |
| `DropRowDuplicates` | `Table::dropDuplicateRows` |
| `AggregateFunctions`, `LongAggregateFunction`, `StringAggregateFunction` | `t.summarize("amount", sum).by("customer")` |
| `TablesawProcessor`, `TableProcessor`, `CompositeProcessor`, `Tablesaw.processors` | a `pipe` for each |
| `Tablesaw.fork`, `TablesawForker` | `.pipe(Table::copy)` |
| `Tables.hasColumn` | `t.containsColumn("name")` |
| `Tablesaw.print`, `printAll`, `printSchema`, `printStructure`, `TablesawPrinter` | `t.print()`, `t.printAll()`, `t.structure()` |
| `TablesawPlot` | [a page of HTML](/doc/06-tablesaw.md#other-sources-and-targets) |
| `TablesawCache` | removed |

### Descriptions of Tables

The JSON files that describe a CSV still work, with a few differences:

* `add_row_index` is ignored, and there is no `index` column by default, see `AddColumnRowIndex` above
* `sample_size` is ignored, the whole file is read
* `column_count` is only used for files without a header
* the `TEXT` type doesn't exist in Tablesaw any more, use `STRING`
* the charset is UTF-8 by default, rather than the one of the machine
* dates are [in ISO 8601](/doc/06-tablesaw.md#dates), unless a format is given
* they only describe CSVs, not JSON
* the ones in YAML need [a reader for YAML](/doc/02-commons.md#other-formats)

### To DFLib

| 0.8, with Tablesaw | with DFLib |
|---|---|
| `TablesawCSVParser` | `FlowDataFrame.readCsv(Csv.loader().longCol("amount"))` |
| `TablesawCSVWrite` | `FlowDataFrame.writeCsv()`, then `FlowFile.write()` |
| `Tablesaw.where`, the `Criterion` methods, `DropRowMissing` | `t.rows($str("name").eq("bob")).select()`, with `isNull()`, `isNotNull()`, `in(...)`, `not(...)` |
| `Tablesaw.select`, `SelectColumn`, `RemoveColumn` | `t.cols("a", "b").select()`, `t.colsExcept("c").select()` |
| `RenameColumn` and its variants | `t.cols("a").as("b")` |
| `AddColumn`, `AddColumnFill`, `FillColumn`, `CloneColumn` | `t.cols("twice").merge($long("amount").mul(2))`, `$val(0L)`, `$col("other")` |
| `AddColumnRowIndex` | `t.cols("index").merge(rowNum())` |
| `MapColumn`, `MapColumnInto`, `RegexReplace`, `StringReplace`, `ParseDate` | `$str("at").mapVal(at -> ...)` |
| `MapMissing`, `ModifyColumnMissing` | `t.cols("name").fillNulls("?")` |
| `ModifyRow` | `t.rows(condition).merge(...)` |
| `StringConcatColumn` | `concat($col("a"), " ", $col("b"))` |
| `DropRowDuplicates` | `t.rows().unique().select()` |
| `AggregateFunctions` | `t.group("customer").agg($long("amount").sum())` |
| `Tablesaw.fork` | not needed, as a table never changes |
| `Tables.hasColumn` | `FlowDataFrame.requireColumns("a")` |
| `Tablesaw.print` | `Printers.tabular.print(t)` |

## Removed Libraries

| 0.8 | instead |
|---|---|
| `JsoupStreamParser`, `JsoupURLParser` | `Jsoup.parse(in, charset, uri)` in a `pipe`, as in [this example](/doc/02-commons.md#http), or [`noleme-flow-connect-crawl`](/doc/17-crawl.md) |
| `RegexReplacer` | `text -> text.replaceAll(...)` |
| `BasicSentenceSplitter`, `BasicSentenceTokenizer`, `BasicTokenFrequency`, `BasicTokenMapping` | the JDK's `BreakIterator` for splitting sentences and words |
| `ETL` and its exceptions | `Flow.createPipeline`, `Flow.createParallel` |
| the Bitey dataframe classes | removed |
