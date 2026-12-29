# Tables with DFLib

`noleme-flow-connect-dflib` reads and writes CSVs as tables of [DFLib](https://dflib.org).
What happens in between is written with DFLib itself, in a `pipe`.

There is a [similar library](/doc/06-tablesaw.md) for Tablesaw. Neither needs the other.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-dflib</artifactId>
    <version>0.10</version>
</dependency>
```

> 🔮 At the time of this writing, it is built on a milestone of DFLib 2.0 (`2.0.0-M7`), whose API may still change before the final version.

## Steps

| step | from → to | |
|---|---|---|
| `FlowDataFrame.readCsv()`, `readCsv(loader)`, `readCsv(loader, separator)` | `InputStream → DataFrame` | |
| `FlowDataFrame.writeCsv()` | `DataFrame → byte[]` | |
| `FlowDataFrame.rows(row)` | `DataFrame → Generator<O>` | what a row becomes is a lambda, or `FlowDataFrame::asMap` for a map of its values |
| `FlowDataFrame.ofMaps()` | `Collection<Map<String, ?>> → DataFrame` | a column for each name that any of them has |
| `FlowDataFrame.join(type, columns...)` | `(DataFrame, DataFrame) → DataFrame` | on columns that both have, which are there once |
| `FlowDataFrame.concat()` | `Collection<DataFrame> → DataFrame` | the tables of a stream, one under the other ; a column that some don't have is empty for them |
| `FlowDataFrame.requireColumns(names...)` | `DataFrame → DataFrame` | fails if one is missing |

## Reading and Writing a CSV

From a CSV to another one:

```java
static Recipient<Path> report(Path orders, Path totals)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount"))) // the other columns are strings
        .pipe(table -> table
            .group("customer")
            .agg($col("customer").first().as("customer"), $long("amount").sum().as("total"))
            .sort($col("total").desc())
            .materialize()
        )
        .pipe(FlowDataFrame.writeCsv())
        .join(Flow.from(() -> totals), FlowFile.write())
        .collect()
    ;
}
```

Columns hold strings, except for those that the loader gives a type to.

`readCsv` refuses a row that doesn't have as many values as the header.
On its own, DFLib 2.0.0-M7 gives wrong values for them without an error: a row that is too short is merged with the next one, and with three columns, `1,2,3,4` has `3,4` in the last one.

> 💡 The separator is a parameter of `readCsv` because this check needs it, the one of the loader is ignored.

## Working on a Table

A table never changes, each operation returns another one:

```java
static Recipient<DataFrame> cleaned(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().emptyStringIsNull().longCol("amount", 0)))
        .pipe(FlowDataFrame.requireColumns("id", "customer", "amount"))
        .pipe(table -> table
            .rows($col("customer").isNotNull()).select()
            .rows().unique("id").select()
            .cols("customer").merge($str("customer").mapVal(name -> name.strip().toLowerCase()))
            .cols("row").merge(rowNum())
            .cols("id", "customer", "amount").selectAs("order", "customer", "cents")
            .materialize()
        )
        .collect()
    ;
}
```

`requireColumns` is there because DFLib doesn't complain about a missing column when making records out of a table, it gives nulls and zeros.

When you're not sure of what a table holds, print it:

```java
static Node print(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount")))
        .sink(table -> System.out.println(Printers.tabular.print(table)))
    ;
}
```

Joining two tables, which are read at the same time on the parallel runtime:

```java
static Recipient<DataFrame> joined(Path orders, Path customers)
{
    var names = Flow.from(() -> customers)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv())
    ;
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount")))
        .join(names, (left, right) -> left
            .leftJoin(right).on("customer", "id")
            .cols("customer", "amount", "name")
            .select()
            .materialize()
        )
        .collect()
    ;
}
```

When both have the columns that they are joined on, DFLib keeps them twice, as `shop` and `shop_`.
With an outer join, each only has a value for the rows of its own table.
`FlowDataFrame.join` keeps one of each, which always has a value:

```java
static Recipient<DataFrame> leftOver(Path sales, Path stock)
{
    var left = Flow.from(() -> stock)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("left")))
    ;
    return Flow.from(() -> sales)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("sold")))
        .join(left, FlowDataFrame.join(JoinType.full, "shop", "product"))
        .collect()
    ;
}
```

`rows` streams a table row by row:

```java
record Total(String customer, long amount) {}

static Recipient<Collection<String>> rowByRow(Path orders)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount")))
        .pipe(FlowDataFrame.requireColumns("customer", "amount"))
        .stream(FlowDataFrame.rows(row -> new Total(row.get("customer", String.class), row.getLong("amount")))).setMaxParallelism(4)
        .pipe(total -> total.customer() + " owes " + total.amount()) // or a request per row
        .accumulate()
        .collect()
    ;
}
```

### Computed Columns

DFLib computes most columns when they are first read.
If two branches read the same table at the same time, they may get in each other's way and make the run fail.

The rule is simple: a step which returns a table ends with `.materialize()`, which computes everything right away.

```java
record Reports(DataFrame largest, DataFrame perCustomer) {}

static Recipient<Reports> branches(Path orders)
{
    var table = Flow.from(() -> orders)
        .open(Files::newInputStream)
        .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount"))) // materialized, so that both can read it at once
    ;
    var largest = table.pipe(all -> all.sort($col("amount").desc()).head(2).materialize());
    var perCustomer = table.pipe(all -> all.group("customer").agg($col("customer").first().as("customer"), $long("amount").sum().as("total")).materialize());

    return largest.join(perCustomer, Reports::new).collect();
}
```

> 🚨 Nothing can check this for you, and it only fails once in a while.

## Other Sources

A table from the rows of a database, with the [`jdbc`](/doc/05-jdbc.md) connector:

```java
static Recipient<DataFrame> fromDatabase(DataSource database)
{
    return Flow.open(database::getConnection)
        .open(FlowJdbc.query("select * from orders order by id"))
        .stream(FlowJdbc.rows(JdbcSamples::order))
        .accumulate(orders -> DataFrame
            .byRow(Extractor.$col(Order::customer), Extractor.$long(Order::amount))
            .columnNames("customer", "amount")
            .ofIterable(orders)
        )
        .collect()
    ;
}
```

Or without naming the columns twice, for any query:

```java
static Recipient<DataFrame> anyQuery(DataSource database, String sql)
{
    return Flow.open(database::getConnection)
        .open(FlowJdbc.query(sql))
        .stream(FlowJdbc.rows(FlowJdbc::asMap))
        .accumulate(rows -> FlowDataFrame.ofMaps().transform(rows))
        .collect()
    ;
}
```

## Slices

| slice | from → to | |
|---|---|---|
| `DflibOneDataFrame(read, nameColumn)` | `Contents → DataFrame` | makes a single table of many contents, with a column for the name of each |

```java
static Recipient<DataFrame> directory(Path directory)
{
    return Flow.from(() -> directory)
        .pipe(new FilesOpenAll("*.csv", 4))
        .pipe(new DflibOneDataFrame(FlowDataFrame.readCsv(Csv.loader().longCol("amount")), "shop")) // a column tells which file a row comes from
        .collect()
    ;
}
```

All of them need to have the same columns, in any order.
DFLib's own `union` only keeps the ones they all have, `DflibOneDataFrame` fails instead. For tables that aren't meant to be the same, there is `FlowDataFrame.concat()`, which keeps every column.

## In a File

The module of [flow files](13-flow-files.md) is [`dflib`](16-all-steps.md#dflib). Its steps take DFLib's expressions as text, so a file can filter, compute, join and group:

```yaml
connections:
  shop: { type: files, config: { path: /data/shop } }

steps:
  orders-name:    { type: flow.text, config: { text: orders.csv } }
  orders-file:    { type: files.read, in: orders-name }
  orders:         { type: dflib.read-csv, in: orders-file, config: { columns: [{ name: amount, type: INTEGER }] } }
  customers-name: { type: flow.text, config: { text: customers.csv } }
  customers-file: { type: files.read, in: customers-name }
  customers:      { type: dflib.read-csv, in: customers-file }
  named:          { type: dflib.join, in: [orders, customers], config: { on: [customer], how: LEFT } }
  totals:
    type: dflib.query
    in: named
    config:
      where: long(amount) > 0
      by: [country]
      values: country, count() as orders, sum(long(amount)) as total
      sort: long(total) desc
      first: 10
  result: { type: flow.collect, in: totals, config: { name: totals } }
```

* `dflib.query` filters, computes, groups, sorts and limits, in that order, and each part is optional. Each is also a step of its own, such as `dflib.where`.
* A column is a text unless its expression tells otherwise: `long(amount)`, `decimal(price)` or `date(day)`. When the column holds text, `castAsLong(amount)` converts it.
* `dflib.table` makes a table of a list, and `dflib.table-all` of the items of a stream, such as the rows of `jdbc.query`. `dflib.rows` goes the other way.

The expressions also work from Java, where each step is a class, such as `DflibQueryTable`: see [Steps by Name](01-principles.md#steps-by-name).

## What Can Go Wrong

| | |
|---|---|
| a row has too few or too many values | the run fails, and names the line |
| a connection drops, or a text isn't UTF-8 | the run fails |
| a value isn't a number in a `longCol` | the run fails, without naming the row nor the column ; an empty value fails as well, `longCol("amount", 0)` takes it as 0 |
| there are spaces after a closing quote | the run fails |
| a value is empty | it is an empty string rather than a null, unless the loader has `emptyStringIsNull()` |
| `Flow.interrupt` is called inside of a function given to DFLib, e.g. to `mapVal` | the run fails, as DFLib wraps the exception ; interrupt in a step of its own |
| a table doesn't fit in memory | the run fails ; stream its rows with [`FlowJson.values`](/doc/02-commons.md#files) and a CSV reader instead |
