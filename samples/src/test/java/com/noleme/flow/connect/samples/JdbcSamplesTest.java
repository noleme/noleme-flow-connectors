package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static com.noleme.flow.connect.samples.Orders.C;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JdbcSamplesTest
{
    @TempDir
    private Path dir;
    private DataSource database;

    @BeforeEach
    void create() throws Exception
    {
        this.database = this.database("a.db");
    }

    @ParameterizedTest @EnumSource
    void loadThenRead(Runner runner) throws Exception
    {
        var orders = IntStream.range(0, 1_200).mapToObj(i -> new Order("" + i, "ada", 1, A.at())).toArray(Order[]::new);
        runner.run(JdbcSamples.load(Files.write(this.dir.resolve("orders"), Orders.lines(orders)), this.database));
        var total = JdbcSamples.streamRows(this.database);
        assertEquals(1_200L, runner.run(total).get(total));
    }

    @ParameterizedTest @EnumSource
    void export(Runner runner) throws Exception
    {
        this.save(this.database, A, B, C);
        var file = JdbcSamples.export(this.database, "ada", this.dir.resolve("ada"));
        assertEquals(new String(Orders.lines(A, C)) + "\n", Files.readString(runner.run(file).get(file)));
    }

    @ParameterizedTest @EnumSource
    void allOrNothing(Runner runner) throws Exception
    {
        this.save(this.database, new Order("1", "ada", 7, A.at()));
        var refused = Files.write(this.dir.resolve("orders"), Orders.lines(A, B, new Order(null, "ada", 1, A.at())));
        assertThrows(RunException.class, () -> runner.run(JdbcSamples.allOrNothing(refused, this.database)));
        assertEquals(7L, this.total(this.database));
        runner.run(JdbcSamples.allOrNothing(Files.write(refused, Orders.lines(A, B)), this.database));
        assertEquals(1_700L, this.total(this.database));
    }

    @ParameterizedTest @EnumSource
    void enrich(Runner runner) throws Exception
    {
        this.execute(this.database, "insert into customers values ('ada', 'Ada L.')");
        var named = JdbcSamples.enrich(Files.write(this.dir.resolve("orders"), Orders.lines(A, B)), this.database);
        assertEquals(List.of(new JdbcSamples.Named(A, List.of("Ada L.")), new JdbcSamples.Named(B, List.of())), List.copyOf(runner.run(named).get(named)));
    }

    @ParameterizedTest @EnumSource
    void copyNewRows(Runner runner) throws Exception
    {
        var copy = this.database("b.db");
        this.save(this.database, A, B, C);
        this.save(copy, new Order("1", "ada", 7, A.at()));
        runner.run(JdbcSamples.copyNewRows(this.database, copy));
        assertEquals(7L + 200 + 2_000, this.total(copy));
    }

    @ParameterizedTest @EnumSource
    void copyAll(Runner runner) throws Exception
    {
        var copy = this.database("b.db");
        this.save(this.database, A, B, C);
        this.save(copy, new Order("1", "ada", 7, A.at()));
        runner.run(JdbcSamples.copyAll(this.database, copy));
        assertEquals(7L + 200 + 2_000, this.total(copy));
    }

    @ParameterizedTest @EnumSource
    void hourlyTotals(Runner runner) throws Exception
    {
        this.execute(this.database, "insert into totals values ('2026-12-23T08:00:00Z', 'ada', 7)");
        runner.run(JdbcSamples.hourlyTotals(this.database, Flow.stream(() -> new IterableGenerator<>(List.of(A, B, C)))));
        var totals = FlowJdbc.lookup(this.database, "select amount from totals order by hour, customer", (_, _) -> {}, row -> row.getLong(1)).transform(1);
        assertEquals(List.of(7L, 200L, 2_000L), totals);
    }

    private DataSource database(String name) throws Exception
    {
        var database = new SQLiteDataSource();
        database.setUrl("jdbc:sqlite:" + this.dir.resolve(name));
        this.execute(database, "create table orders (id text primary key not null, customer text, amount integer, at text)");
        this.execute(database, "create table customers (id text, name text)");
        this.execute(database, "create table totals (hour text, customer text, amount integer, primary key (hour, customer))");
        return database;
    }

    private void execute(DataSource database, String sql) throws Exception
    {
        try (var connection = database.getConnection(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void save(DataSource database, Order... orders) throws Exception
    {
        Runner.SERIAL.run(JdbcSamples.allOrNothing(Files.write(this.dir.resolve("saved"), Orders.lines(orders)), database));
    }

    private Object total(DataSource database) throws Exception
    {
        var total = JdbcSamples.streamRows(database);
        return Runner.SERIAL.run(total).get(total);
    }
}
