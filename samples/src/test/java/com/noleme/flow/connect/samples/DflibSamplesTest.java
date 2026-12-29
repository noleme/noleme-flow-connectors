package com.noleme.flow.connect.samples;

import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Runner;
import org.dflib.DataFrame;
import org.dflib.csv.Csv;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DflibSamplesTest
{
    private static final String CSV = "id,customer,amount\n1,ada,1500\n2,bob,200\n3,ada,2000\n";

    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void report(Runner runner) throws Exception
    {
        var file = DflibSamples.report(this.write("orders.csv", CSV), this.dir.resolve("totals.csv"));
        assertEquals(List.of("customer,total", "ada,3500", "bob,200"), Files.readAllLines(runner.run(file).get(file)));
    }

    @ParameterizedTest @EnumSource
    void directory(Runner runner) throws Exception
    {
        this.write("a.csv", CSV);
        this.write("b.csv", "id,customer,amount\n4,eve,5\n");
        var all = DflibSamples.directory(this.dir);
        assertEquals("id,customer,amount,shop\n1,ada,1500,a.csv\n2,bob,200,a.csv\n3,ada,2000,a.csv\n4,eve,5,b.csv\n", csv(runner.run(all).get(all)));
    }

    @ParameterizedTest @EnumSource
    void largest(Runner runner) throws Exception
    {
        var table = DflibSamples.largest(this.write("orders.csv", CSV + "4,eve,5000\n"));
        assertEquals("customer,total\neve,5000\nada,3500\n", csv(runner.run(table).get(table)));
    }

    @ParameterizedTest @EnumSource
    void cleaned(Runner runner) throws Exception
    {
        var table = DflibSamples.cleaned(this.write("orders.csv", "id,customer,amount\n1, Ada ,1500\n1,Ada,1500\n2,,200\n3,BOB,\n"));
        assertEquals("order,customer,cents\n1,ada,1500\n3,bob,0\n", csv(runner.run(table).get(table)));

        var missing = DflibSamples.cleaned(this.write("missing.csv", "id,amount\n1,1500\n"));
        var failure = assertThrows(RunException.class, () -> runner.run(missing));
        assertTrue(failure.getMessage().contains("missing columns [customer] in [id, amount]"), failure.getMessage());
    }

    @ParameterizedTest @EnumSource
    void branches(Runner runner) throws Exception
    {
        var reports = DflibSamples.branches(this.write("orders.csv", CSV));
        var both = runner.run(reports).get(reports);
        assertEquals("id,customer,amount\n3,ada,2000\n1,ada,1500\n", csv(both.largest()));
        assertEquals("customer,total\nada,3500\nbob,200\n", csv(both.perCustomer()));
    }

    @ParameterizedTest @EnumSource
    void joined(Runner runner) throws Exception
    {
        var table = DflibSamples.joined(this.write("orders.csv", CSV), this.write("customers.csv", "id,name\nada,Ada L.\n"));
        assertEquals("customer,amount,name\nada,1500,Ada L.\nbob,200,\nada,2000,Ada L.\n", csv(runner.run(table).get(table)));
    }

    @ParameterizedTest @EnumSource
    void leftOver(Runner runner) throws Exception
    {
        var table = DflibSamples.leftOver(
            this.write("sales.csv", "shop,product,sold\nlyon,tea,5\nlyon,mug,3\n"),
            this.write("stock.csv", "product,shop,left\ntea,lyon,9\ntea,lille,1\n")
        );
        assertEquals("shop,product,sold,left\nlyon,tea,5,9\nlyon,mug,3,\nlille,tea,,1\n", csv(runner.run(table).get(table)));
    }

    @ParameterizedTest @EnumSource
    void rowByRow(Runner runner) throws Exception
    {
        var rows = DflibSamples.rowByRow(this.write("orders.csv", CSV));
        assertEquals(List.of("ada owes 1500", "bob owes 200", "ada owes 2000"), List.copyOf(runner.run(rows).get(rows)));
    }

    @ParameterizedTest @EnumSource
    void print(Runner runner) throws Exception
    {
        runner.run(DflibSamples.print(this.write("orders.csv", CSV)));
    }

    private Path write(String name, String content) throws Exception
    {
        return Files.writeString(this.dir.resolve(name), content);
    }

    private static String csv(DataFrame table)
    {
        return Csv.saver().saveToString(table).replace("\r\n", "\n");
    }
}
