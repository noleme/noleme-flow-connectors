# SQL Databases

`noleme-flow-connect-jdbc` streams the rows of a query, looks up values, and writes collections in a transaction.
It has no dependency of its own, the driver and the connection pool are yours to pick.

```xml
<dependency>
    <groupId>com.noleme</groupId>
    <artifactId>noleme-flow-connect-jdbc</artifactId>
    <version>0.10</version>
</dependency>
```

## Steps

| step | from → to | |
|---|---|---|
| `FlowJdbc.query(sql)`, `query(sql, parameters)` | `Connection → ResultSet` | |
| `FlowJdbc.rows(row)` | `ResultSet → Generator<O>` | rows are read as they are needed |
| `FlowJdbc.lookup(database, sql, binding, row)` | `I → List<O>` | a query per item, for a few rows |
| `FlowJdbc.writeAll(database, sql, binding)` | `Loader<Collection<I>>` | a transaction for the whole collection |

What a row becomes is a lambda, and the examples below mostly use this one:

```java
static Order order(ResultSet row) throws SQLException
{
    return new Order(row.getString("id"), row.getString("customer"), row.getLong("amount"), Instant.parse(row.getString("at")));
}
```

Rows can also stay [as they are](#without-a-class), with `FlowJdbc::asMap` for reading them and `NamedSql` for writing them.

## Reading

A connection is opened, then a query, and the rows are streamed out of it:

```java
static Recipient<Long> streamRows(DataSource database)
{
    return Flow.open(database::getConnection)
        .open(FlowJdbc.query("select * from orders order by id"))
        .stream(FlowJdbc.rows(JdbcSamples::order)).setMaxParallelism(8) // rows are read as they are needed
        .pipe(Order::amount)
        .accumulate(amounts -> amounts.stream().mapToLong(Long::longValue).sum())
        .collect()
    ;
}
```

`query` turns auto-commit off and sets a fetch size of 1,000 rows.
Without both, PostgreSQL's driver loads every row in memory before giving the first one.

> 🚨 As a result, a statement that changes rows shouldn't be given to `query`: nothing would commit it.

A query can have parameters:

```java
static Recipient<Path> export(DataSource database, String customer, Path target)
{
    var file = Flow.open(() -> new PendingFile(target));

    var written = Flow.open(database::getConnection)
        .open(FlowJdbc.query("select * from orders where customer = ?", query -> query.setString(1, customer)))
        .stream(FlowJdbc.rows(JdbcSamples::order))
        .pipe(FlowJson.write())
        .join(file, (order, out) -> out.appendLine(order))
        .accumulate(Collection::size)
    ;
    return file.waitFor(written).pipe(PendingFile::commit).collect();
}
```

A value can also be looked up for each item, typically for adding something to it:

```java
record Named(Order order, List<String> names) {}

static Recipient<Collection<Named>> enrich(Path orders, DataSource database)
{
    var each = Flow.from(() -> orders)
        .open(Files::newInputStream)
        .stream(FlowJson.values(Order.class)).setMaxParallelism(8) // no more than the pool has connections
    ;
    var names = each.pipe(FlowJdbc.lookup(
        database,
        "select name from customers where id = ?",
        (query, order) -> query.setString(1, order.customer()),
        row -> row.getString("name")
    ));
    return each
        .join(names, Named::new)
        .accumulate()
        .collect()
    ;
}
```

> 💡 Each lookup takes a connection, keep `setMaxParallelism` below the size of your pool.

## Writing

`writeAll` takes a collection, so what goes in a transaction is up to the flow.
Here, 500 rows at a time:

```java
private static final String SAVE = "insert into orders (id, customer, amount, at) values (?, ?, ?, ?) on conflict (id) do update set amount = excluded.amount";

private static final FlowJdbc.Binding<Order> ORDER = (statement, order) -> {
    statement.setString(1, order.id());
    statement.setString(2, order.customer());
    statement.setLong(3, order.amount());
    statement.setString(4, order.at().toString());
};
```

```java
static Node load(Path orders, DataSource database)
{
    var lines = FlowText.lines();

    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .stream(in -> BatchGenerator.of(lines.transform(in), 500))
        .pipe(batch -> batch.stream().map(String::getBytes).toList())
        .pipe(Flow.aggregate(FlowJson.parseBytes(Order.class))) // each value of the batch
        .sink(FlowJdbc.writeAll(database, SAVE, ORDER)) // a transaction per batch
    ;
}
```

Batches that were written before a failure stay in the database, and the next run writes them again.
This is why the SQL above says what to do with a row that exists already.

Accumulating the stream first makes it a single transaction:

```java
static Node allOrNothing(Path orders, DataSource database)
{
    return Flow.from(() -> orders)
        .open(Files::newInputStream)
        .stream(FlowJson.values(Order.class)).setMaxParallelism(8)
        .interruptIf(order -> order.amount() == 0)
        .accumulate() // they are all held in memory, for a single transaction
        .sink(FlowJdbc.writeAll(database, SAVE, ORDER))
    ;
}
```

Copying from a database to another one, starting from the last row that was copied:

```java
record Asked(Connection connection, String after) {}

static Node copyNewRows(DataSource from, DataSource to)
{
    var last = Flow.from(() -> "").pipe(FlowJdbc.lookup(
        to,
        "select coalesce(max(id), '') as last from orders",
        (_, _) -> {},
        row -> row.getString("last")
    ));
    return Flow.open(from::getConnection)
        .join(last, (connection, after) -> new Asked(connection, after.getFirst()))
        .open(asked -> FlowJdbc.query("select * from orders where id > ? order by id", query -> query.setString(1, asked.after())).transform(asked.connection()))
        .stream(rows -> BatchGenerator.of(FlowJdbc.rows(JdbcSamples::order).transform(rows), 500))
        .sink(FlowJdbc.writeAll(to, SAVE, ORDER))
    ;
}
```

### Without a Class

`FlowJdbc::asMap` makes a map of a row, by the names of its columns.
`NamedSql` goes the other way: it is a statement whose parameters are written as `:name`, and it binds each of them to the value which has that name.

```java
private static final NamedSql SAVE_ROW = NamedSql.of("insert into orders (id, customer, amount, at) values (:id, :customer, :amount, :at) on conflict (id) do nothing");
```

```java
static Node copyAll(DataSource from, DataSource to)
{
    return Flow.open(from::getConnection)
        .open(FlowJdbc.query("select * from orders"))
        .stream(rows -> BatchGenerator.of(FlowJdbc.rows(FlowJdbc::asMap).transform(rows), 500)) // a map per row
        .sink(FlowJdbc.writeAll(to, SAVE_ROW.sql(), SAVE_ROW.binding(row -> row))) // each :name takes the value of that column
    ;
}
```

`binding` takes a function from an item to its values: `row -> row` for a map, or `order -> Map.of("id", order.id(), …)` for something else.
A name that has no value fails, a value that is null doesn't.

What looks like a name but isn't stays as it is: what is between quotes, in a comment, or a cast such as `::date`.

`${key}` names a value that is the same for every item, and is given with the statement: `NamedSql.of("… where day = ${day} and id = :id", Map.of("day", day))`.

### Windows

With windows, totals for each hour:

```java
record Hourly(Instant hour, String customer, long amount) {}

static Node hourlyTotals(DataSource database, FlowOut<Order> orders)
{
    return orders
        .timed(Order::at, Watermarks.bounded(Duration.ofMinutes(5)))
        .accumulate(Window.tumbling(Duration.ofHours(1)), (hour, inHour) -> {
            var totals = new ArrayList<Hourly>();
            CommonsSamples.totals(inHour).forEach((customer, amount) -> totals.add(new Hourly(hour, customer, amount)));
            return totals;
        })
        /* The first result of an hour is the complete one: a run that starts again mustn't replace it */
        .sink(FlowJdbc.writeAll(database, "insert into totals (hour, customer, amount) values (?, ?, ?) on conflict (hour, customer) do nothing", (statement, total) -> {
            statement.setString(1, total.hour().toString());
            statement.setString(2, total.customer());
            statement.setLong(3, total.amount());
        }))
    ;
}
```

## Slices

| slice | from → to | |
|---|---|---|
| `JdbcQueryEach(database, sql, binding, row)` | `I → O` | a query per item, whose rows are streamed |
| `JdbcQueryItems(database, sql)` | `I → Map` | the same for items of any type, whose fields the query names, as in `where id = :id` |
| `JdbcQueryRows(database, sql)` | `Void → Map` | the rows of a query |

`JdbcQueryEach` is the counterpart of `lookup` for queries which return a lot of rows.
Here, each customer has their own file:

```java
static Recipient<Collection<Path>> filePerCustomer(DataSource database, List<String> customers, Path directory)
{
    var each = Flow.stream(() -> new IterableGenerator<>(customers)).setMaxParallelism(2); // two connections at once

    return each
        .pipe(new JdbcQueryEach<>(database, "select * from orders where customer = ?", (query, customer) -> query.setString(1, customer), JdbcSamples::order))
        .pipe(FlowJson.write())
        .pipe(new FilesWriteLines(each.pipe(customer -> directory.resolve(customer + ".jsonl")))) // a stream in a stream: a file per customer
        .accumulate()
        .collect()
    ;
}
```

## In a File

The module of [flow files](13-flow-files.md) is [`jdbc`](16-all-steps.md#jdbc). This flow copies the large orders of a database to another one:

```yaml
connections:
  shop:    { type: jdbc, config: { url: "jdbc:postgresql://shop.example.com/shop", user: reader, password: { secret: SHOP_PASSWORD } } }
  reports: { type: jdbc, config: { url: "jdbc:postgresql://reports.example.com/reports", user: writer, password: { secret: REPORTS_PASSWORD } } }

steps:
  orders:
    type: jdbc.query
    connection: shop
    config: { sql: "select id, customer, amount from orders where amount >= 1000" }
  saved:
    type: jdbc.write
    connection: reports
    in: orders
    config:
      sql: >-
        insert into large_orders (id, customer, amount) values (:id, :customer, :amount)
        on conflict (id) do update set amount = excluded.amount
  result: { type: flow.collect, in: saved, config: { name: rows } }
```

* `:id` is the field `id` of each item. An item without fields, such as a text, is `:value`.
* `jdbc.write` writes all the items of a stream in one transaction, so they are all in memory. `jdbc.write-each` has a transaction for each.
* `${day}` is the input `day` of the run.

Both are always values. Whatever someone types, it can't change what the SQL does:

| | |
|---|---|
| `where day = ${day}` | the value itself, with its type |
| `where name like '%${name}%'` | a text with the value in it |
| `where day > date '${day}' - interval '${days} days'` | the same, for a date or a duration |
| `where id in (${ids})` | each value of a list, which can't be empty |

So an input can't be the name of a table or a column, nor a part of the SQL such as `desc`. For that, write one step for each case.

A [`jdbc` connection](16-all-steps.md#connections-of-jdbc) opens a pool, which needs two more dependencies: `io.agroal:agroal-pool`, and the driver of your database.

From Java, the connection is the record `JdbcDatabase`, and each step is a class, such as `JdbcWriteItems`: see [Steps by Name](01-principles.md#steps-by-name).

## Settings

`FlowJdbc.query(sql, parameters, properties)` can take a `JdbcProperties`, which has a single setting: `fetchSize`, how many rows the driver reads ahead, 1,000 by default. Lower it if rows are large.

## What Can Go Wrong

| | |
|---|---|
| a row is refused | the whole collection is rolled back, and the run fails |
| the connection drops while rows are read | the run fails |
| the connection drops while rows are written | the run fails, and the database rolls back |
| all the connections of the pool are in use | it depends on the pool, most of them wait for a while and then fail |
| a run is interrupted while the database computes an answer | the parallel runtime stops right away, the pipeline one waits for the answer |

> 💡 PostgreSQL is the one database we have tried this on, along with SQLite. For MySQL, the driver likely needs `useCursorFetch=true` in its URL to stream rows.
