package com.noleme.flow.connect.jdbc;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.node.Node;
import com.noleme.flow.stream.StreamGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowJdbcTest
{
    @TempDir
    private Path dir;
    private Database database;

    private static final String SAVE = "insert into orders (id, amount) values (?, ?) on conflict (id) do update set amount = excluded.amount";
    private static final FlowJdbc.Binding<Order> ORDER = (statement, order) -> {
        statement.setString(1, order.id());
        statement.setLong(2, order.amount());
    };
    private static final FlowJdbc.Row<Order> ROW = row -> new Order(row.getString("id"), row.getLong("amount"));

    private record Order(String id, long amount) {}

    @BeforeEach
    void create() throws Exception
    {
        this.database = new Database(this.dir.resolve("db"), "create table orders (id text primary key not null, amount integer check (amount >= 0))");
    }

    @ParameterizedTest @EnumSource
    void writesThenReads(Runner runner) throws Exception
    {
        var orders = orders(2_500);
        runner.run(this.write(orders));
        var read = this.read("select * from orders order by cast(id as integer)").setMaxParallelism(8).accumulate().collect();
        assertEquals(orders, List.copyOf(runner.run(read).get(read)));
        var none = this.read("select * from orders where amount > 5000").accumulate().collect();
        assertEquals(List.of(), List.copyOf(runner.run(none).get(none)));
        assertEquals(0, this.database.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void aQueryWithParameters(Runner runner) throws Exception
    {
        runner.run(this.write(orders(10)));
        var read = Flow.open(this.database.source()::getConnection)
            .open(FlowJdbc.query("select * from orders where amount > ? and id <> ? order by id", query -> {
                query.setLong(1, 6);
                query.setString(2, "8");
            }))
            .stream(FlowJdbc.rows(ROW))
            .accumulate()
            .collect()
        ;
        assertEquals(List.of(new Order("7", 7), new Order("9", 9)), List.copyOf(runner.run(read).get(read)));
    }

    /* The step that follows gets the first row before the last one is read */
    @ParameterizedTest @EnumSource
    void rowsAreReadAsTheyAreNeeded(Runner runner) throws Exception
    {
        runner.run(this.write(orders(1_000)));
        var isRead = new AtomicBoolean();
        var isLastRead = new ArrayList<Boolean>();
        var rows = Flow.open(this.database.source()::getConnection)
            .open(FlowJdbc.query("select * from orders order by amount"))
            .stream(FlowJdbc.rows(row -> {
                isRead.compareAndSet(false, row.getLong("amount") == 999);
                return row.getString("id");
            }))
            .sink(_ -> isLastRead.add(isRead.get()))
        ;
        runner.run(rows);
        assertEquals(1_000, isLastRead.size());
        assertFalse(isLastRead.getFirst());
    }

    @ParameterizedTest @EnumSource
    void aRowThatCantBeRead(Runner runner) throws Exception
    {
        runner.run(this.write(orders(100)));
        var isCutOff = new AtomicBoolean(true);
        var count = Flow.open(this.database.source()::getConnection)
            .open(FlowJdbc.query("select * from orders order by amount"))
            .stream(FlowJdbc.rows(row -> {
                if (isCutOff.get() && row.getLong("amount") == 50)
                    throw new SQLException("cut off");
                return ROW.read(row);
            }))
            .accumulate(Collection::size)
            .collect()
        ;
        assertEquals("cut off", cause(assertThrows(RunException.class, () -> runner.run(count))).getMessage());
        assertEquals(0, this.database.stillOpen());
        isCutOff.set(false);
        assertEquals(100, runner.run(count).get(count));
    }

    @ParameterizedTest @EnumSource
    void aQueryThatIsRefused(Runner runner) throws Exception
    {
        var failure = assertThrows(RunException.class, () -> runner.run(this.read("select * from invoices").sink(_ -> {})));
        assertTrue(cause(failure).getMessage().contains("no such table: invoices"), cause(failure).getMessage());
        assertEquals(0, this.database.stillOpen());
    }

    /* A connection may be kept for many queries */
    @Test
    void aStatementGoesWithItsRows() throws Exception
    {
        try (var connection = this.database.source().getConnection()) {
            var rows = FlowJdbc.query("select * from orders").transform(connection);
            var statement = rows.getStatement();
            assertFalse(statement.isClosed());
            assertInstanceOf(Next.End.class, FlowJdbc.rows(ROW).transform(rows).next());
            rows.close();
            assertTrue(statement.isClosed());

            var failed = new AtomicReference<Statement>();
            assertThrows(SQLException.class, () -> FlowJdbc.query("select ?", query -> {
                failed.set(query);
                throw new SQLException("made up");
            }).transform(connection));
            assertTrue(failed.get().isClosed());
        }
    }

    /* PostgreSQL's driver loads every row at once without both. SQLite's needs neither */
    @Test
    void whatADriverNeedsToStream() throws Exception
    {
        var calls = new ArrayList<String>();
        FlowJdbc.query("select 1").transform(recording(Connection.class, calls, recording(PreparedStatement.class, calls, null)));
        assertTrue(calls.containsAll(List.of("setAutoCommit false", "setFetchSize 1000")), calls::toString);
    }

    @ParameterizedTest @EnumSource
    void looksUp(Runner runner) throws Exception
    {
        runner.run(this.write(List.of(new Order("1", 10), new Order("2", 20), new Order("3", 20))));
        int before = this.database.opened();
        var found = stream(List.of(10L, 20L, 30L)).setMaxParallelism(2)
            .pipe(FlowJdbc.<Long, String>lookup(this.database.source(), "select id from orders where amount = ? order by id", (query, amount) -> query.setLong(1, amount), row -> row.getString("id")))
            .accumulate()
            .collect()
        ;
        assertEquals(List.of(List.of("1"), List.of("2", "3"), List.of()), List.copyOf(runner.run(found).get(found)));
        assertEquals(3, this.database.opened() - before);
        assertEquals(0, this.database.stillOpen());
    }

    /* A pool gives no more than its size */
    @ParameterizedTest @EnumSource
    void aConnectionByValue(Runner runner) throws Exception
    {
        runner.run(stream(IntStream.range(0, 200).boxed().toList()).setMaxParallelism(3)
            .pipe(FlowJdbc.<Integer, Integer>lookup(this.database.source(), "select ?", (query, i) -> query.setInt(1, i), row -> row.getInt(1)))
            .sink(_ -> {}));
        assertTrue(this.database.mostOpen() <= 3, () -> this.database.mostOpen() + " at once");
        assertEquals(0, this.database.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void aLookupThatFails(Runner runner) throws Exception
    {
        this.database.execute("insert into orders values ('1', 1), ('2', 2)");
        var isRefused = new AtomicBoolean(true);
        var found = stream(List.of("1", "2")).pipe(FlowJdbc.<String, Long>lookup(
            this.database.source(),
            "select amount from orders where id = ?",
            (query, id) -> query.setString(1, id),
            row -> {
                if (isRefused.get() && row.getLong("amount") == 2)
                    throw new SQLException("cut off");
                return row.getLong("amount");
            }
        )).accumulate().collect();
        assertEquals("cut off", cause(assertThrows(RunException.class, () -> runner.run(found))).getMessage());
        assertEquals(0, this.database.stillOpen());
        isRefused.set(false);
        assertEquals(List.of(List.of(1L), List.of(2L)), List.copyOf(runner.run(found).get(found)));
    }

    /* The first ones were written by then */
    @ParameterizedTest @EnumSource
    void allOrNothing(Runner runner) throws Exception
    {
        this.database.execute("insert into orders values ('1', 7)");
        var failure = assertThrows(RunException.class, () -> runner.run(this.write(List.of(new Order("1", 10), new Order("2", 20), new Order("3", -1)))));
        assertTrue(cause(failure).getMessage().contains("CHECK constraint failed"), cause(failure).getMessage());
        assertEquals(List.of("7"), this.database.read("select amount from orders"));
        assertEquals(0, this.database.stillOpen());

        var fixed = this.write(List.of(new Order("1", 10), new Order("2", 20)));
        runner.run(fixed);
        runner.run(fixed);
        assertEquals(List.of("10", "20"), this.database.read("select amount from orders order by id"));
    }

    @ParameterizedTest @EnumSource
    void aValueThatCantBeBound(Runner runner) throws Exception
    {
        var write = Flow.from(() -> List.of(1, 2)).sink(FlowJdbc.writeAll(this.database.source(), SAVE, (statement, i) -> {
            if (i == 2)
                throw new IllegalStateException("2 can't be written");
            ORDER.bind(statement, new Order("" + i, i));
        }));
        assertEquals("2 can't be written", cause(assertThrows(RunException.class, () -> runner.run(write))).getMessage());
        assertEquals(List.of(), this.database.read("select id from orders"));
        assertEquals(0, this.database.stillOpen());
    }

    /* The roll back fails as well: that isn't the reason */
    @Test
    void aConnectionThatIsCutOff() throws Exception
    {
        this.database.fail("commit", "rollback");
        var cause = assertThrows(SQLException.class, () -> FlowJdbc.writeAll(this.database.source(), SAVE, ORDER).load(orders(3)));
        assertEquals("cut off during commit", cause.getMessage());
        assertEquals("cut off during rollback", cause.getSuppressed()[0].getMessage());
        this.database.fail();
        assertEquals(List.of(), this.database.read("select id from orders"));
        assertEquals(0, this.database.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void nothingToWrite(Runner runner) throws Exception
    {
        runner.run(this.write(List.of()));
        assertEquals(List.of(), this.database.read("select id from orders"));
        assertEquals(0, this.database.stillOpen());
    }

    private static <T> T recording(Class<T> type, List<String> calls, PreparedStatement prepared)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (_, method, arguments) -> {
            calls.add(method.getName() + " " + (arguments == null ? "" : arguments[0]));
            return method.getName().equals("prepareStatement") ? prepared : null;
        }));
    }

    private Node write(List<Order> orders)
    {
        return Flow.from(() -> orders).sink(FlowJdbc.writeAll(this.database.source(), SAVE, ORDER));
    }

    private StreamGenerator<ResultSet, Order> read(String sql)
    {
        return Flow.open(this.database.source()::getConnection).open(FlowJdbc.query(sql)).stream(FlowJdbc.rows(ROW));
    }

    private static <T> StreamGenerator<List<T>, T> stream(List<T> values)
    {
        return Flow.from(() -> values).stream(list -> {
            var left = list.iterator();
            return () -> left.hasNext() ? Next.item(left.next()) : Next.end();
        });
    }

    private static List<Order> orders(int count)
    {
        return IntStream.range(0, count).mapToObj(i -> new Order("" + i, i)).toList();
    }

    private static Throwable cause(Throwable failure)
    {
        return failure.getCause();
    }
}
