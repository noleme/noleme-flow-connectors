package com.noleme.flow.connect.tablesaw.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.slice.FilesOpenAll;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tech.tablesaw.api.ColumnType;
import tech.tablesaw.api.Table;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TablesawOneTableTest
{
    @TempDir
    private Path dir;

    /* Columns in another order, and a file without rows */
    @ParameterizedTest @EnumSource
    void severalFiles(Runner runner) throws Exception
    {
        this.write("lyon", "id,amount\n1,10\n2,20\n");
        this.write("nice", "id,amount\n");
        this.write("paris", "amount,id\n30,3\n");
        var table = this.table().collect();
        assertEquals("id,amount,shop\n1,10,lyon.csv\n2,20,lyon.csv\n3,30,paris.csv\n", csv(runner.run(table).get(table)));
    }

    @ParameterizedTest @EnumSource
    void manyFiles(Runner runner) throws Exception
    {
        for (int i = 0; i < 50; i++)
            this.write("" + (10 + i), "id,amount\n" + (i + ",1\n").repeat(i));
        var table = this.table().collect();
        var ids = runner.run(table).get(table).stringColumn("id").asList();
        assertEquals(IntStream.range(0, 50).boxed().flatMap(i -> IntStream.range(0, i).mapToObj(_ -> "" + i)).toList(), ids);
    }

    @ParameterizedTest @EnumSource
    void noFile(Runner runner) throws Exception
    {
        var table = this.table().collect();
        assertEquals("", csv(runner.run(table).get(table)));
    }

    /* Tablesaw would leave out what the first file doesn't have, and not tell which file has a column with the name of the new one */
    @ParameterizedTest @EnumSource
    void columnsThatDontMatch(Runner runner) throws Exception
    {
        this.write("lyon", "id,amount\n1,10\n");
        for (var csv : List.of("id,amount,note\n4,40,x\n", "ref,amount\n4,40\n", "id,amount,shop\n4,40,mine\n"))
        {
            this.write("nice", csv);
            var failure = assertThrows(RunException.class, () -> runner.run(this.table()));
            assertTrue(failure.getMessage().contains("nice.csv has "), failure.getMessage());
            assertTrue(failure.getMessage().contains("(in one table#1"), failure.getMessage());
        }
        this.write("nice", "id,amount\n4,40\n");
        var table = this.table().collect();
        assertEquals(List.of("lyon.csv", "nice.csv"), runner.run(table).get(table).stringColumn("shop").asList());
    }

    private FlowOut<Table> table()
    {
        return Flow.from(() -> this.dir)
            .pipe(new FilesOpenAll("*.csv", 4))
            .pipe(new TablesawOneTable(FlowTablesaw.readCsv(Map.of("amount", ColumnType.LONG)), "shop"))
        ;
    }

    private void write(String name, String csv) throws IOException
    {
        Files.writeString(this.dir.resolve(name + ".csv"), csv);
    }

    private static String csv(Table table) throws Exception
    {
        return new String(FlowTablesaw.writeCsv().transform(table));
    }
}
