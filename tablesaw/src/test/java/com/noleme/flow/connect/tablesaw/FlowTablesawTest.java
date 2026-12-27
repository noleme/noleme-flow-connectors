package com.noleme.flow.connect.tablesaw;

import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Broken;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tech.tablesaw.api.ColumnType;
import tech.tablesaw.api.LongColumn;
import tech.tablesaw.api.StringColumn;
import tech.tablesaw.api.Table;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.SequenceInputStream;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowTablesawTest
{
    private static final Map<String, ColumnType> AMOUNT = Map.of("amount", ColumnType.LONG);

    @ParameterizedTest @EnumSource
    void fromCsvToCsv(Runner runner) throws Exception
    {
        var opened = new Opened();
        var csv = Flow.from(() -> "id,amount,note\n1,10,a\n2,,b\n3,30,c\n")
            .open(opened.counting(FlowTablesawTest::in))
            .pipe(FlowTablesaw.readCsv(Map.of("amount", ColumnType.LONG, "note", ColumnType.SKIP)))
            .pipe(table -> table.where(table.column("amount").isNotMissing()))
            .pipe(FlowTablesaw.writeCsv())
            .collect()
        ;
        assertEquals("id,amount\n1,10\n3,30\n", new String(runner.run(csv).get(csv)));
        assertEquals(1, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    /* One step reads them all: it mustn't keep anything of one for the next */
    @ParameterizedTest @EnumSource
    void severalAtOnce(Runner runner) throws Exception
    {
        var totals = Flow.from(() -> IntStream.range(1, 50).iterator())
            .stream(left -> () -> left.hasNext() ? Next.item(left.next()) : Next.end()).setMaxParallelism(8)
            .open(i -> in("id,amount\n" + (i + ",1\n").repeat(i)))
            .pipe(FlowTablesaw.readCsv(AMOUNT))
            .pipe(table -> (int) table.longColumn("amount").sum())
            .accumulate()
            .collect()
        ;
        assertEquals(IntStream.range(1, 50).boxed().toList(), List.copyOf(runner.run(totals).get(totals)));
    }

    /* The last two rows could be taken for comments. Tablesaw drops a NUL as it does a space */
    @Test
    void nothingIsLostOrGuessed() throws Exception
    {
        var table = FlowTablesaw.readCsv().transform(in("id,country\n007,NA\n1.0,null\ntrue,*\n#1,FR\n\0x,FR\n"));
        assertEquals(List.of("007", "1.0", "true", "#1", "x"), table.stringColumn("id").asList());
        assertEquals(List.of("NA", "null", "*", "FR", "FR"), table.stringColumn("country").asList());
    }

    /* Excel writes one: it would be in the name of the first column */
    @Test
    void byteOrderMark() throws Exception
    {
        assertEquals(5L, FlowTablesaw.readCsv(AMOUNT).transform(in("\uFEFFamount,id\n5,1\n")).longColumn("amount").get(0));
    }

    /* What the docs warn about: Tablesaw does it, and nothing in it can be told not to */
    @Test
    void commasOfANumber() throws Exception
    {
        var table = FlowTablesaw.readCsv(Map.of("price", ColumnType.DOUBLE), csv -> csv.separator(';')).transform(in("id;price\n1;1,5\n"));
        assertEquals(15, table.doubleColumn("price").get(0));
    }

    @Test
    void emptyIsMissing() throws Exception
    {
        var table = FlowTablesaw.readCsv(AMOUNT).transform(in("id,amount\n,5\nb,\n"));
        assertTrue(table.column("id").isMissing(0) && table.column("amount").isMissing(1));
        assertEquals(1, table.longColumn("amount").countMissing());
    }

    @Test
    void noRows() throws Exception
    {
        var table = FlowTablesaw.readCsv(AMOUNT).transform(in("id,amount\n"));
        assertEquals(List.of(ColumnType.STRING, ColumnType.LONG), table.types());
        assertEquals("id,amount\n", new String(FlowTablesaw.writeCsv().transform(table)));
        assertEquals("", new String(FlowTablesaw.writeCsv().transform(Table.create())));
    }

    @Test
    void aRowIsAMap() throws Exception
    {
        var rows = FlowTablesaw.rows(FlowTablesaw::asMap).transform(FlowTablesaw.readCsv(AMOUNT).transform(in("id,amount\na,5\nb,\n")));
        assertEquals("[{id=a, amount=5}, {id=b, amount=null}]", List.of(((Next.Item<?>) rows.next()).value(), ((Next.Item<?>) rows.next()).value()).toString());
    }

    @Test
    void format() throws Exception
    {
        assertEquals(5L, FlowTablesaw.readCsv(AMOUNT, csv -> csv.separator(';')).transform(in("id;amount\n1;5\n")).longColumn("amount").get(0));
        var noHeader = assertThrows(IllegalArgumentException.class, () -> FlowTablesaw.readCsv(Map.of(), csv -> csv.header(false)).transform(in("007,5\n")));
        assertTrue(noHeader.getMessage().contains("without a header"), noHeader.getMessage());
    }

    @Test
    void refused()
    {
        var charset = "id,name\n1,café\n".getBytes(StandardCharsets.ISO_8859_1);
        assertThrows(MalformedInputException.class, () -> FlowTablesaw.readCsv().transform(new ByteArrayInputStream(charset)));
        assertRefused("row 2 and column amount", AMOUNT, "id,amount\n1,5\n1,x\n");
        assertRefused("row 1 and column amount", AMOUNT, "id,amount\n1,1.5\n");
        assertRefused("Row number 2 contains 1 columns. 3 expected", Map.of(), "id,name,city\n1,ada,lyon\n2\n");
        assertRefused("Row number 1 contains 3 columns. 2 expected", Map.of(), "id,name\n1,ada,x\n");
        assertRefused("missing columns [amount] in [id, cents]", AMOUNT, "id,cents\n1,5\n");
        assertRefused("missing columns [amount] in []", AMOUNT, "");
        assertRefused("duplicate name id", Map.of(), "id,id\n1,2\n");
        assertRefused("(4096)", Map.of(), "id\n" + "x".repeat(5_000) + "\n");
    }

    private static void assertRefused(String why, Map<String, ColumnType> types, String csv)
    {
        var message = assertThrows(Exception.class, () -> FlowTablesaw.readCsv(types).transform(in(csv))).getMessage();
        assertTrue(message.contains(why), message);
    }

    /* The step that opened it is the one to close it, and the next run reads it whole */
    @ParameterizedTest @EnumSource
    void aConnectionThatDrops(Runner runner) throws Exception
    {
        var opened = new Opened();
        var isDropped = new AtomicBoolean(true);
        var rows = Flow.from(() -> "id,amount\n1,10\n2,20\n")
            .open(opened.counting(csv -> isDropped.get() ? new SequenceInputStream(in(csv), new Broken(0)) : in(csv)))
            .pipe(FlowTablesaw.readCsv(AMOUNT))
            .pipe(Table::rowCount)
            .collect()
        ;
        assertEquals("dropped", root(assertThrows(RunException.class, () -> runner.run(rows))).getMessage());
        isDropped.set(false);
        assertEquals(2, runner.run(rows).get(rows));
        assertEquals(2, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    @ParameterizedTest @ValueSource(ints = {1, 1_000, 200_000})
    void neverAPartOfTheRows(int size) throws Exception
    {
        var start = csv(size);
        /* The parser misses the failure of its thread once in a while */
        for (int i = 0; i < 1_000_000 / (size + 1_000); i++)
            assertThrows(IOException.class, () -> FlowTablesaw.readCsv(AMOUNT).transform(new SequenceInputStream(in(start), new Broken(0))));
        assertEquals(0, readingThreads());
    }

    /* What a client library throws, and what the parser's thread doesn't catch */
    @Test
    void anyFailureOfTheStream() throws Exception
    {
        for (var thrown : List.of(new IllegalStateException("dropped"), new StackOverflowError("dropped")))
        {
            var failure = assertThrows(IOException.class, () -> FlowTablesaw.readCsv().transform(new SequenceInputStream(in(csv(10)), new Throwing(thrown))));
            assertSame(thrown, failure.getCause());
        }
    }

    @Test
    void anInterruptionIsNotTheEnd() throws Exception
    {
        var reading = Thread.currentThread();
        var rest = new ByteArrayInputStream("1,1\n".repeat(300_000).getBytes()) {
            @Override
            public synchronized int read(byte[] buffer, int offset, int length)
            {
                reading.interrupt();
                return super.read(buffer, offset, length);
            }
        };
        assertThrows(InterruptedIOException.class, () -> FlowTablesaw.readCsv().transform(new SequenceInputStream(in(csv(300_000)), rest)));
        assertTrue(Thread.interrupted());
    }

    /* The parser closes the rest of the text, which is no failure of its own */
    @Test
    void theReasonOfAFailureIsKept()
    {
        var rows = csv(300_000).replace("0,0\n", "0,x\n");
        for (int i = 0; i < 20; i++)
            assertRefused("row 1 and column amount", AMOUNT, rows);
    }

    @Test
    void noThreadIsLeftByAFailure() throws Exception
    {
        var large = csv(300_000).replace("0,0\n", "0,x\n");
        for (int i = 0; i < 5; i++)
            assertThrows(Exception.class, () -> FlowTablesaw.readCsv(AMOUNT).transform(in(large)));
        assertEquals(0, readingThreads());
    }

    /* Read by another library: Tablesaw's reader drops the spaces around a value that has no quotes */
    @Test
    void writesWhatTheTableHolds() throws Exception
    {
        var bits = List.of("a", "é", " ", ",", "\"", "\n", "#", "NA", ";", "'", "\\", "\t", "😀");
        var random = new Random(20261223);
        var values = Stream.generate(() -> random.ints(random.nextInt(6), 0, bits.size()).mapToObj(bits::get).collect(Collectors.joining()))
            .limit(5_000)
            .toList()
        ;
        var table = Table.create(StringColumn.create("text", values), LongColumn.create("line", IntStream.range(0, 5_000).asLongStream()));
        try (var rows = new CsvMapper().readerFor(String[].class).with(CsvParser.Feature.WRAP_AS_ARRAY).<String[]>readValues(FlowTablesaw.writeCsv().transform(table))) {
            assertEquals("text", rows.next()[0]);
            for (int i = 0; i < values.size(); i++)
                assertEquals(List.of(values.get(i), "" + i), List.of(rows.next()));
        }
    }

    @ParameterizedTest @EnumSource
    void rowByRow(Runner runner) throws Exception
    {
        var ids = Flow.from(() -> in("id\n" + IntStream.range(0, 100).mapToObj(i -> i + "\n").collect(Collectors.joining())))
            .pipe(FlowTablesaw.readCsv())
            .stream(FlowTablesaw.rows(row -> row.getString("id"))).setMaxParallelism(8)
            .accumulate()
            .collect()
        ;
        assertEquals(IntStream.range(0, 100).mapToObj(i -> "" + i).toList(), List.copyOf(runner.run(ids).get(ids)));
    }

    /* Tablesaw gives the same row each time */
    @Test
    void rows() throws Exception
    {
        var rows = FlowTablesaw.rows(row -> row.getString("id")).transform(FlowTablesaw.readCsv().transform(in("id\na\nb\n")));
        var first = rows.next();
        assertEquals(Next.item("b"), rows.next());
        assertEquals(Next.item("a"), first);
        assertEquals(Next.end(), rows.next());
    }

    private static InputStream in(String text)
    {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static Throwable root(Throwable failure)
    {
        return failure.getCause() == null ? failure : root(failure.getCause());
    }

    /* Tablesaw reads in a thread of its own, which takes a moment to stop */
    private static long readingThreads() throws Exception
    {
        long threads = 1;
        for (int i = 0; i < 50 && threads > 0; i++)
        {
            Thread.sleep(20);
            threads = Thread.getAllStackTraces().keySet().stream().filter(thread -> thread.getName().contains("unVocity")).count();
        }
        return threads;
    }

    private static String csv(int rows)
    {
        return IntStream.range(0, rows).mapToObj(i -> i + "," + i + "\n").collect(Collectors.joining("", "id,amount\n", ""));
    }

    private static final class Throwing extends InputStream
    {
        private final Throwable thrown;

        private Throwing(Throwable thrown)
        {
            this.thrown = thrown;
        }

        @Override
        public int read()
        {
            switch (this.thrown)
            {
                case RuntimeException e -> throw e;
                case Error e -> throw e;
                default -> throw new AssertionError(this.thrown);
            }
        }
    }
}
