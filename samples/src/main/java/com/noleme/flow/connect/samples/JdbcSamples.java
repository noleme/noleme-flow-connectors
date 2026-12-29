package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.FlowText;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.connect.commons.generator.BatchGenerator;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.jdbc.JdbcDatabase;
import com.noleme.flow.connect.jdbc.NamedSql;
import com.noleme.flow.connect.jdbc.slice.JdbcQueryRows;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;

final class JdbcSamples
{
    private JdbcSamples() {}

    static Order order(ResultSet row) throws SQLException
    {
        return new Order(row.getString("id"), row.getString("customer"), row.getLong("amount"), Instant.parse(row.getString("at")));
    }

    /**
     * Streams the rows of a table, and sums them.
     */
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

    /**
     * Exports the result of a query to a file, one JSON value per line.
     */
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

    private static final String SAVE = "insert into orders (id, customer, amount, at) values (?, ?, ?, ?) on conflict (id) do update set amount = excluded.amount";

    private static final FlowJdbc.Binding<Order> ORDER = (statement, order) -> {
        statement.setString(1, order.id());
        statement.setString(2, order.customer());
        statement.setLong(3, order.amount());
        statement.setString(4, order.at().toString());
    };

    /**
     * Loads a file into a table, 500 rows per transaction.
     */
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

    /**
     * Loads a file in one transaction: all of it, or nothing.
     */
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

    private static final NamedSql SAVE_ROW = NamedSql.of("insert into orders (id, customer, amount, at) values (:id, :customer, :amount, :at) on conflict (id) do nothing");

    /**
     * Copies rows as they are, without a class for them.
     */
    static Node copyAll(DataSource from, DataSource to)
    {
        return Flow.open(from::getConnection)
            .open(FlowJdbc.query("select * from orders"))
            .stream(rows -> BatchGenerator.of(FlowJdbc.rows(FlowJdbc::asMap).transform(rows), 500)) // a map per row
            .sink(FlowJdbc.writeAll(to, SAVE_ROW.sql(), SAVE_ROW.binding(row -> row))) // each :name takes the value of that column
        ;
    }

    record Named(Order order, List<String> names) {}

    /**
     * Adds the name of its customer to each order.
     */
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

    record Asked(Connection connection, String after) {}

    /**
     * Copies to another database the rows that it doesn't have yet.
     */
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

    record Hourly(Instant hour, String customer, long amount) {}

    /**
     * Totals per hour, inserted once.
     */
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
}
