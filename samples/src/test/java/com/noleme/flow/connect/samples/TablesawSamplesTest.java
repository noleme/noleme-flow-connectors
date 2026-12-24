package com.noleme.flow.connect.samples;

import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.sqlite.SQLiteDataSource;
import tech.tablesaw.api.Table;

import javax.sql.DataSource;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TablesawSamplesTest
{
    private static final String CSV = "id,customer,amount\n1,ada,1500\n2,bob,200\n3,ada,2000\n";

    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void report(Runner runner) throws Exception
    {
        var file = TablesawSamples.report(this.write("orders.csv", CSV), this.dir.resolve("totals.csv"));
        assertEquals("customer,total\nada,3500\nbob,200\n", Files.readString(runner.run(file).get(file)));
    }

    @ParameterizedTest @EnumSource
    void cleaned(Runner runner) throws Exception
    {
        var table = TablesawSamples.cleaned(this.write("orders.csv", "id,customer,amount\n1,Ada,1500\n1,Ada,1500\n2,,7\n3, BOB ,\n4,NA,1\n"));
        assertEquals("id,customer,cents\n1,ada,1500\n3,bob,0\n4,na,1\n", csv(runner.run(table).get(table)));
    }

    @ParameterizedTest @EnumSource
    void missingColumn(Runner runner) throws Exception
    {
        var table = TablesawSamples.cleaned(this.write("orders.csv", "id,customer,cents\n1,ada,1500\n"));
        var failure = assertThrows(RunException.class, () -> runner.run(table));
        assertTrue(failure.getCause().getMessage().contains("[amount] in [id, customer, cents]"), failure.getCause().getMessage());
    }

    @ParameterizedTest @EnumSource
    void directory(Runner runner) throws Exception
    {
        this.write("a.csv", CSV);
        this.write("b.csv", "id,customer,amount\n4,eve,5\n");
        this.write("c.csv", "id,customer,amount\n0,zoe,6\n");
        var all = TablesawSamples.directory(this.dir);
        assertEquals("id,customer,amount,shop\n1,ada,1500,a.csv\n2,bob,200,a.csv\n3,ada,2000,a.csv\n4,eve,5,b.csv\n0,zoe,6,c.csv\n", csv(runner.run(all).get(all)));
    }

    @ParameterizedTest @EnumSource
    void print(Runner runner) throws Exception
    {
        runner.run(TablesawSamples.print(this.write("orders.csv", CSV)));
    }

    @ParameterizedTest @EnumSource
    void rowByRow(Runner runner) throws Exception
    {
        var rows = TablesawSamples.rowByRow(this.write("orders.csv", CSV + "4,eve,\n"));
        assertEquals(List.of("ada owes 1500", "bob owes 200", "ada owes 2000"), List.copyOf(runner.run(rows).get(rows)));
    }

    @ParameterizedTest @EnumSource
    void branches(Runner runner) throws Exception
    {
        var reports = TablesawSamples.branches(this.write("orders.csv", CSV));
        var both = runner.run(reports).get(reports);
        assertEquals("id,customer,amount,large\n1,ada,1500,true\n2,bob,200,false\n3,ada,2000,true\n", csv(both.flagged()));
        assertEquals("customer,Sum [amount]\nada,3500.0\nbob,200.0\n", csv(both.perCustomer()));
    }

    @ParameterizedTest @EnumSource
    void joined(Runner runner) throws Exception
    {
        var table = TablesawSamples.joined(this.write("orders.csv", CSV), this.write("customers.csv", "id,name\nada,Ada L.\n"));
        assertEquals("id,customer,amount,name\n1,ada,1500,Ada L.\n2,bob,200,\n3,ada,2000,Ada L.\n", csv(runner.run(table).get(table)));
    }

    @ParameterizedTest @EnumSource
    void toDatabaseAndBack(Runner runner) throws Exception
    {
        var database = this.database();
        var orders = IntStream.range(1_000, 2_200).mapToObj(i -> i + ",ada," + i + "\n").collect(Collectors.joining("", "id,customer,amount\n", ""));
        runner.run(TablesawSamples.toDatabase(this.write("orders.csv", orders), database));
        var table = TablesawSamples.fromDatabase(database);
        var read = runner.run(table).get(table);
        assertEquals(1_200, read.rowCount());
        assertEquals(IntStream.range(1_000, 2_200).sum(), read.numberColumn("amount").sum());
    }

    @ParameterizedTest @EnumSource
    void fromRecords(Runner runner) throws Exception
    {
        var table = TablesawSamples.fromRecords(Files.write(this.dir.resolve("orders"), Orders.lines(A, B)));
        assertEquals("customer,amount\nada,1500\nbob,200\n", csv(runner.run(table).get(table)));
    }

    @ParameterizedTest @EnumSource
    void described(Runner runner) throws Exception
    {
        var orders = this.dir.resolve("orders.csv");
        Files.writeString(orders, "N° commande;Montant;at;notes\n007;5;2026-12-23T08:10:00Z;x\n", Charset.forName("windows-1252"));
        var table = TablesawSamples.described(orders, this.write("orders.json", """
            {
                "separator": ";",
                "charset": "windows-1252",
                "columns": [
                    {"header": "N° commande", "name": "id", "type": "STRING"},
                    {"header": "Montant", "name": "amount", "type": "LONG"},
                    {"name": "at", "type": "INSTANT"}
                ]
            }
            """));
        var read = runner.run(table).get(table);
        assertEquals(List.of("id", "amount", "at"), read.columnNames());
        assertEquals("007", read.stringColumn("id").get(0));
        assertEquals(A.at(), read.instantColumn("at").get(0));
    }

    @ParameterizedTest @EnumSource
    void withoutHeader(Runner runner) throws Exception
    {
        var table = TablesawSamples.withoutHeader(this.write("payments.csv", "007;ada;03/04/2026;1500\n"));
        var read = runner.run(table).get(table);
        assertEquals(List.of("order", "paid", "amount"), read.columnNames());
        assertEquals(LocalDate.of(2026, 4, 3), read.dateColumn("paid").get(0));
        assertEquals(1500L, read.longColumn("amount").get(0));
    }

    @ParameterizedTest @EnumSource
    void chart(Runner runner) throws Exception
    {
        var page = TablesawSamples.chart(this.write("orders.csv", CSV), this.dir.resolve("chart.html"));
        var html = Files.readString(runner.run(page).get(page));
        assertTrue(html.contains("[\"ada\",\"bob\"]") && html.contains("[3500.0, 200.0]"), html);
    }

    private DataSource database() throws Exception
    {
        var database = new SQLiteDataSource();
        database.setUrl("jdbc:sqlite:" + this.dir.resolve("orders.db"));
        try (var connection = database.getConnection(); var statement = connection.createStatement()) {
            statement.execute("create table orders (id text primary key not null, customer text, amount integer)");
        }
        return database;
    }

    private Path write(String name, String content) throws Exception
    {
        return Files.writeString(this.dir.resolve(name), content);
    }

    private static String csv(Table table) throws Exception
    {
        return new String(FlowTablesaw.writeCsv().transform(table));
    }
}
