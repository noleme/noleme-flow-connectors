package com.noleme.flow.connect.jdbc.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.jdbc.Database;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcQueryEachTest
{
    @TempDir
    private Path dir;
    private Database database;

    @BeforeEach
    void create() throws Exception
    {
        this.database = new Database(this.dir.resolve("db"), "create table orders (id integer, customer integer)");
        this.database.execute("insert into orders values " + IntStream.range(0, 1_000).mapToObj(i -> "(" + i + ", " + i % 20 + ")").collect(Collectors.joining(", ")));
    }

    @ParameterizedTest @EnumSource
    void theRowsOfEach(Runner runner) throws Exception
    {
        /* The last one has no row */
        var orders = this.orders(21, "select id from orders where customer = ? order by id").accumulate(List::copyOf).accumulate().collect();
        var expected = IntStream.rangeClosed(0, 20).mapToObj(customer -> IntStream.range(0, 1_000).filter(i -> i % 20 == customer).boxed().toList()).toList();
        assertEquals(expected, List.copyOf(runner.run(orders).get(orders)));
        assertEquals(1 + 1 + 21, this.database.opened());
        assertEquals(0, this.database.stillOpen());
        assertTrue(this.database.mostOpen() <= 4, () -> this.database.mostOpen() + " at once");
    }

    /* For a single value, it starts a stream */
    @ParameterizedTest @EnumSource
    void ofOneValue(Runner runner) throws Exception
    {
        var count = Flow.from(() -> 3)
            .pipe(new JdbcQueryEach<>(this.database.source(), "select id from orders where customer = ?", (query, customer) -> query.setInt(1, customer), row -> row.getInt("id")))
            .accumulate(Collection::size)
            .collect()
        ;
        assertEquals(50, runner.run(count).get(count));
        assertEquals(0, this.database.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void aQueryThatIsRefused(Runner runner) throws Exception
    {
        var failure = assertThrows(RunException.class, () -> runner.run(this.orders(10, "select id from invoices where customer = ?").sink(_ -> {})));
        assertTrue(failure.getMessage().contains("(in query each#1"), failure.getMessage());
        assertTrue(failure.getCause().getMessage().contains("no such table: invoices"), failure.getCause().getMessage());
        assertEquals(0, this.database.stillOpen());

        this.database.execute("create table invoices (id integer, customer integer)");
        runner.run(this.orders(10, "select id from invoices where customer = ?").sink(_ -> {}));
        assertEquals(0, this.database.stillOpen());
    }

    private FlowOut<Integer> orders(int customers, String sql)
    {
        return Flow.from(() -> IntStream.range(0, customers).iterator())
            .stream(left -> () -> left.hasNext() ? Next.item(left.next()) : Next.end()).setMaxParallelism(4)
            .pipe(new JdbcQueryEach<>(this.database.source(), sql, (query, customer) -> query.setInt(1, customer), row -> row.getInt("id")))
        ;
    }
}
