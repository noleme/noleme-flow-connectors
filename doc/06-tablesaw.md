# Tables with Tablesaw

`noleme-flow-connect-tablesaw` reads and writes CSVs as tables of [Tablesaw](https://github.com/jtablesaw/tablesaw).
What happens in between is written with Tablesaw itself, in a `pipe`.

There is a [similar library](/doc/10-dflib.md) for DFLib. Neither needs the other.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-tablesaw</artifactId>
    <version>0.10</version>
</dependency>
```

## Steps

| step | from → to | |
|---|---|---|
| `FlowTablesaw.readCsv()`, `readCsv(types)`, `readCsv(types, format)` | `InputStream → Table` | every column, as strings unless they are given a type |
| `FlowTablesaw.readCsv(properties)`, `readCsv(properties, format)` | `InputStream → Table` | the columns of a [description](#describing-a-csv) |
| `FlowTablesaw.writeCsv()` | `Table → byte[]` | |
| `FlowTablesaw.rows(row)` | `Table → Generator<O>` | what a row becomes is a lambda, or `FlowTablesaw::asMap` for a map of its values |

## Reading and Writing a CSV

From a CSV to another one:

```java
static Recipient<Path> report(Path orders, Path totals)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG))) // the other columns are strings
        .pipe(table -> table.summarize("amount", sum).by("customer"))
        .pipe(sums -> Table.create(
            sums.column("customer"),
            sums.doubleColumn("Sum [amount]").asLongColumn().setName("total") // Tablesaw's sums are doubles
        ))
        .pipe(sums -> sums.sortDescendingOn("total"))
        .pipe(FlowTablesaw.writeCsv())
        .join(Flow.from(() -> totals), FlowFile.write())
        .collect()
    ;
}
```

Columns hold strings, except for those that are given a type.
A CSV that doesn't have one of these columns is refused, and so is a row that is too short or too long.

This differs from what Tablesaw does by default, which is guessing the types from the content:

| in the CSV | `Table.read().csv(in)` | `FlowTablesaw.readCsv()` |
|---|---|---|
| `007` | 7 | `007` |
| `NA`, `null` or `*` in a column of text | a missing value | the text |
| a line that starts with `#` | left out, as a comment | read |
| bytes that aren't UTF-8 | `�` | fails |
| `03/04/2026` in a column of dates | the 4th of March | fails, unless a [format](#dates) is given |
| a connection that drops | once in a while, a table with a part of the rows | fails |

If guessing is what you want, it is still a lambda away: `in -> Table.read().csv(in)`.

> 🚨 Tablesaw drops the commas of a number, so `1,5` is read as 15 and no option changes that. Read such a column as strings, then convert it.

The third parameter of `readCsv` gives access to the other options of Tablesaw, e.g. `csv -> csv.separator(';')`.

### Describing a CSV

When a CSV comes from someone else, its separator, its charset and its headers rarely are what you'd like.
All of this can be described in a JSON file, along with the columns that you need:

```json
{
    "separator": ";",
    "charset": "windows-1252",
    "columns": [
        {"header": "N° commande", "name": "id", "type": "STRING"},
        {"header": "Montant", "name": "amount", "type": "LONG"},
        {"name": "at", "type": "INSTANT"}
    ]
}
```

A flow reads the description as any other JSON, and the CSV with it:

```java
static Recipient<Table> described(Path orders, Path description)
{
    var properties = Flow.from(() -> description)
        .open(Files::newInputStream)
        .pipe(FlowJson.parse(TableProperties.class))
    ;
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .join(properties, (in, described) -> FlowTablesaw.readCsv(described).transform(in))
        .collect()
    ;
}
```

The table has the columns `id`, `amount` and `at`, whatever else is in the file.
If one of them isn't there, the run fails.

A column is found in one of two ways, which has to be the same for all of them:

* by its `header`, or by its `name` if there is no `header`
* by its `index`, starting from 0 ; this is for files without a header, or with several columns that have the same one

The same thing can be written in the code, here for a CSV without a header:

```java
private static final TableProperties PAYMENTS = TableProperties.of(
    column("order", STRING).from(0),
    column("paid", LOCAL_DATE).from(2),
    column("amount", LONG).from(3)
).withoutHeader();
```

```java
static Recipient<Table> withoutHeader(Path payments)
{
    return Flow.from(() -> payments)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(PAYMENTS, csv -> csv.separator(';').dateFormat(ofPattern("dd/MM/yyyy"))))
        .collect()
    ;
}
```

| property | | by default |
|---|---|---|
| `name` | the name of the table | none |
| `charset` | | UTF-8 |
| `separator`, `quote_char` | | `,` and `"` |
| `max_chars_per_column` | how long a value can be | 4,096 |
| `has_header` | without one, columns need an `index` | `true` |
| `column_count` | how many columns the file has, for one that has no header and more columns than you describe | |
| `columns` | those to keep | all of them, as strings |

> 💡 Types are those of Tablesaw: `STRING`, `LONG`, `INTEGER`, `DOUBLE`, `BOOLEAN`, `LOCAL_DATE`, `LOCAL_DATE_TIME`, `LOCAL_TIME`, `INSTANT`...

### Dates

Dates are expected in ISO 8601, such as `2026-04-03` or `2026-04-03 10:05:00`, and anything else fails.
For another format, use `dateFormat` or `dateTimeFormat` as in the example above.

> 🚨 This is stricter than Tablesaw on purpose: left to itself, it reads `03/04/2026` as the 4th of March.

## Working on a Table

A step per operation keeps things readable:

```java
static Recipient<Table> cleaned(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        .pipe(table -> table.dropWhere(table.column("customer").isMissing()))
        .pipe(Table::dropDuplicateRows)
        .pipe(table -> table.replaceColumn(table.stringColumn("customer").map(String::toLowerCase)))
        .pipe(table -> table.replaceColumn(table.longColumn("amount").setMissingTo(0L).setName("cents")))
        .collect()
    ;
}
```

When you're not sure of what a table holds, print it:

```java
static Node print(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        .sink(table -> System.out.println(table.print()))
    ;
}
```

Joining two tables, which are read at the same time on the parallel runtime:

```java
static Recipient<Table> joined(Path orders, Path customers)
{
    var names = Flow.from(() -> customers)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv())
    ;
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        .join(names, (left, right) -> left.joinOn("customer").leftOuter(right, "id"))
        .pipe(table -> table.sortOn("id")) // a join gives the rows in the order of its key
        .collect()
    ;
}
```

`rows` streams a table row by row, e.g. for sending a request for each of them:

```java
record Total(String customer, long amount) {}

static Recipient<Collection<String>> rowByRow(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        .pipe(table -> table.dropWhere(table.column("amount").isMissing())) // getLong gives a huge negative number for these
        .stream(FlowTablesaw.rows(row -> new Total(row.getString("customer"), row.getLong("amount")))).setMaxParallelism(4)
        .pipe(total -> total.customer() + " owes " + total.amount()) // or a request per row
        .accumulate()
        .collect()
    ;
}
```

> 💡 Tablesaw gives the same `Row` object each time, and moves it. The function given to `rows` has to take what it needs out of it, rather than returning it.

### Tables That Change

Some methods of Tablesaw return another table, and some change the table they are called on.
It makes no difference in a straight line of steps, but it does as soon as several branches use the same table:

```java
record Reports(Table flagged, Table perCustomer) {}

static Recipient<Reports> branches(Path orders)
{
    var table = Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
    ;
    var flagged = table
        .pipe(Table::copy) // addColumns changes the table that it's given, while the other branch reads it
        .pipe(all -> all.addColumns(BooleanColumn.create("large", all.longColumn("amount").isGreaterThan(1_000), all.rowCount())))
    ;
    var perCustomer = table.pipe(all -> all.summarize("amount", sum).by("customer"));

    return flagged.join(perCustomer, Reports::new).collect();
}
```

The rule is simple: a branch that changes a table starts with `.pipe(Table::copy)`.

* these return another table: `where`, `dropWhere`, `selectColumns`, `rejectColumns`, `sortOn`, `first`, `dropDuplicateRows`, `dropRowsWithMissingValues`, `summarize`, `joinOn`
* these change the table: `addColumns`, `insertColumn`, `replaceColumn`, `removeColumns`, `retainColumns`, `append`, `setName`, and the `set...` methods of a column or a row

> 🚨 `reorderColumns` is in between: it returns another table, but both share the same columns, so changing a value in one changes it in the other.

## Other Sources and Targets

A table from a query, with the [`jdbc`](/doc/05-jdbc.md) connector:

```java
static Recipient<Table> fromDatabase(DataSource database)
{
    return Flow.open(database::getConnection)
        .open(FlowJdbc.query("select customer, amount from orders order by id"))
        .pipe(rows -> Table.read().db(rows)) // the types are those of the query
        .collect()
    ;
}
```

> 🚨 A `decimal` column becomes a `float` there, which gets its cents wrong beyond a hundred thousand. Have the query return whole numbers instead.

A table into a database, in batches:

```java
static Node toDatabase(Path orders, DataSource database)
{
    var rows = FlowTablesaw.rows(row -> new Order(row.getString("id"), row.getString("customer"), row.getLong("amount"), null));

    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        .stream(table -> BatchGenerator.of(rows.transform(table), 500))
        .sink(FlowJdbc.writeAll(database, SAVE, (statement, order) -> {
            statement.setString(1, order.id());
            statement.setString(2, order.customer());
            statement.setLong(3, order.amount());
        }))
    ;
}
```

A table from JSON:

```java
static Recipient<Table> fromRecords(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .stream(FlowJson.values(Order.class))
        .accumulate(all -> Table.create(
            StringColumn.create("customer", all.stream().map(Order::customer)),
            LongColumn.create("amount", all.stream().mapToLong(Order::amount))
        ))
        .collect()
    ;
}
```

> 💡 Tablesaw has a JSON reader, but it guesses types even for strings: `"007"` becomes 7.

And a chart, with `tablesaw-jsplot` as an additional dependency:

```java
static Recipient<Path> chart(Path orders, Path page)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
        .pipe(table -> table.summarize("amount", sum).by("customer"))
        .pipe(sums -> VerticalBarPlot.create("Totals", sums, "customer", "Sum [amount]"))
        .pipe(figure -> Page.pageBuilder(figure, "chart").build().asJavascript()) // a page of HTML, despite its name
        .pipe(html -> html.getBytes(StandardCharsets.UTF_8))
        .join(Flow.from(() -> page), FlowFile.write())
        .collect()
    ;
}
```

> 🚨 Tablesaw doesn't escape what it writes in the page, don't use it with text that comes from your users.

## Slices

| slice | from → to | |
|---|---|---|
| `TablesawOneTable(read, nameColumn)` | `Contents → Table` | makes a single table of many contents, with a column for the name of each |

`TablesawOneTable` works with the files of a directory:

```java
static Recipient<Table> directory(Path directory)
{
    return Flow.from(() -> directory)
        .pipe(new FilesOpenAll("*.csv", 4))
        .pipe(new TablesawOneTable(FlowTablesaw.readCsv(Map.of("amount", LONG)), "shop")) // a column tells which file a row comes from
        .collect()
    ;
}
```

And just as well with the objects of a bucket:

```java
static Recipient<Table> oneTable(S3Client s3)
{
    return Flow.from(() -> S3Location.of("s3://sales/2026/"))
        .pipe(new S3OpenObjects(s3, 4))
        .pipe(new TablesawOneTable(FlowTablesaw.readCsv(Map.of("amount", LONG)), "shop"))
        .collect()
    ;
}
```

All of them need to have the same columns, in any order.
Tablesaw's own `append` leaves out the ones that the first table doesn't have, `TablesawOneTable` fails instead.

## In a File

The module of [flow files](13-flow-files.md) is [`tablesaw`](16-all-steps.md#tablesaw). This is the report of the [first example](#reading-and-writing-a-csv), for all the files of a folder:

```yaml
connections:
  sales: { type: files, config: { path: /data/sales } }

steps:
  files:  { type: files.open, config: { glob: "*.csv" } }
  orders:
    type: tablesaw.one-table
    in: [files.name, files.content]
    config: { nameColumn: shop, csv: { separator: ";", columns: [{ name: customer }, { name: amount, header: Montant, type: INTEGER }] } }
  totals: { type: tablesaw.summarize, in: orders, config: { by: [customer], of: [amount], functions: [SUM, COUNT] } }
  sorted: { type: tablesaw.sort, in: totals, config: { by: ["-Sum [amount]"] } }
  result: { type: flow.collect, in: sorted, config: { name: totals } }
```

These steps read, add up and sort. For filters, computed columns and joins, use the ones of [`dflib`](10-dflib.md#in-a-file).

From Java, each step is a class, such as `TablesawSummarizeRows`: see [Steps by Name](01-principles.md#steps-by-name).

## What Can Go Wrong

| | |
|---|---|
| a value isn't of the type of its column, or a row doesn't have the right number of values | the run fails, and names the row |
| a connection drops midway, or the run is interrupted | the run fails |
| two columns have the same name | the run fails |
| a value has more than 4,096 characters | the run fails, `csv -> csv.maxCharsPerColumn(...)` raises the limit |
| there are spaces around a value without quotes | Tablesaw drops them |
| `row.getLong` is called on a missing value | it returns `-9223372036854775808`, look at `row.isMissing` first |
| a sum of whole numbers | Tablesaw returns a `double`, `asLongColumn()` brings it back |
| a join | rows come back in the order of its key |
| `QuerySupport.date` is used for filtering by quarter, or with `isNotEqualTo` | Tablesaw 0.44.4 returns the wrong rows, use the methods of the column instead: `t.dateColumn("at").isInQ3()` |
