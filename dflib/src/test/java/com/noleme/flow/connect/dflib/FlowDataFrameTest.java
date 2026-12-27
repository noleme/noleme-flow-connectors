package com.noleme.flow.connect.dflib;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.interruption.InterruptionException;
import org.apache.commons.csv.CSVFormat;
import org.dflib.DataFrame;
import org.dflib.JoinType;
import org.dflib.Series;
import org.dflib.csv.Csv;
import org.dflib.csv.CsvLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.dflib.Exp.$col;
import static org.dflib.Exp.$long;
import static org.dflib.Exp.$str;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowDataFrameTest
{
    private static final Pattern SPACES_AFTER_A_QUOTE = Pattern.compile("\" +(,|\\R|$)");

    @ParameterizedTest @EnumSource
    void fromCsvToCsv(Runner runner) throws Exception
    {
        var totals = Flow.<InputStream>from(() -> in("id,customer,amount\n1,ada,1500\n2,bob,200\n3,ada,2000\n"))
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("amount")))
            .pipe(table -> table
                .group("customer")
                .agg($col("customer").first().as("customer"), $long("amount").sum().as("total"))
                .materialize()
            )
            .pipe(FlowDataFrame.writeCsv())
            .collect()
        ;
        assertEquals("customer,total\r\nada,3500\r\nbob,200\r\n", new String(runner.run(totals).get(totals), StandardCharsets.UTF_8));
    }

    /* Every item of the stream reads with the same loader */
    @ParameterizedTest @EnumSource
    void severalAtOnce(Runner runner) throws Exception
    {
        var all = Flow.stream(() -> numbers(200)).setMaxParallelism(8)
            .pipe(i -> (InputStream) in("id,n\n" + (i + ",1\n").repeat(i)))
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("n")))
            .accumulate(tables -> DataFrame.union(tables).materialize())
            .collect()
        ;
        var table = runner.run(all).get(all);
        assertEquals(IntStream.range(0, 200).sum(), table.height());
        assertEquals(IntStream.range(0, 200).boxed().flatMap(i -> Stream.generate(() -> "" + i).limit(i)).toList(), table.getColumn("id").toList());
    }

    @ParameterizedTest @EnumSource
    void rowByRow(Runner runner) throws Exception
    {
        var rows = Flow.<InputStream>from(() -> in(IntStream.range(0, 100).mapToObj(i -> "\n" + i).collect(Collectors.joining("", "id", ""))))
            .pipe(FlowDataFrame.readCsv())
            .stream(FlowDataFrame.rows(row -> row.get("id", String.class))).setMaxParallelism(8)
            .accumulate()
            .collect()
        ;
        assertEquals(IntStream.range(0, 100).mapToObj(i -> "" + i).toList(), List.copyOf(runner.run(rows).get(rows)));
    }

    @Test
    void rows() throws Exception
    {
        var rows = FlowDataFrame.rows(row -> row.get("id", String.class)).transform(read("id\na\nb\n"));
        var first = rows.next();
        assertEquals(Next.item("b"), rows.next());
        assertEquals(Next.item("a"), first);
        assertEquals(Next.end(), rows.next());
    }

    @Test
    void whatIsWrittenIsRead() throws Exception
    {
        assertEquals(List.of(List.of("id", "country"), List.of("#007", "NA"), List.of("1.0", " null "), List.of("", "\"\n")), rows(read("id,country\n#007,NA\r\n1.0, null \n\n,\"\"\"\n\"")));
        assertEquals(List.of(List.of("a", "b"), List.of("1", "2"), List.of("3", "4")), rows(read("a,b\r\n1,2\r\n\r\n3,4\r\n")));
        assertEquals(List.of(List.of("a", "b"), List.of("\uFEFF1", "\uFEFF")), rows(read("a,b\n\uFEFF1,\uFEFF\n")));
        assertEquals(List.of(List.of("a", "b")), rows(read("a,b")));
        assertEquals(List.of(List.of()), rows(read("")));
    }

    @Test
    void theLoaderIsFollowed() throws Exception
    {
        var csv = Csv.loader().emptyStringIsNull().longCol("n", 0).decimalCol("price").cols("n", "price", "id");
        var table = FlowDataFrame.readCsv(csv, ';').transform(in("id;n;price;notes\n;;1234567.89;a,b\n"));
        assertEquals(List.of("n", "price", "id"), List.of(table.getColumnsIndex().toArray()));
        assertEquals(Arrays.asList(0L, new BigDecimal("1234567.89"), null), values(table, 0));
    }

    /* What the loader samples is computed when it is read */
    @Test
    void nothingLeftToCompute() throws Exception
    {
        var table = FlowDataFrame.readCsv(Csv.loader().rowsSample(2)).transform(in("id\na\nb\nc\n"));
        assertEquals(2, table.height());
        assertSame(table.getColumn("id"), table.getColumn("id").materialize());
    }

    /* Excel writes one */
    @Test
    void byteOrderMark() throws Exception
    {
        assertEquals(List.of(List.of("id", "n"), List.of("1", "2")), rows(read("\uFEFFid,n\n1,2\n")));
        assertEquals(List.of(List.of("id", "n"), List.of("1", "2")), rows(read("\uFEFF\"id\",n\n1,2\n")));
        assertEquals(List.of(List.of("id", "n"), List.of("1", "2")), rows(FlowDataFrame.readCsv().transform(new OneByOne("\uFEFFid,n\n1,2\n"))));
        assertEquals(List.of(List.of()), rows(read("\uFEFF")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "a,b,c\n1,2,3\n4,5\n6,7,8\n", "a,b,c\n1,2,3\n4,5", "a,b\n1,2\n\"x\ny\",4,5\n6,7\n", "a,b\n1,2\n3,4,5", "a,b\n1,2\n3,4,\n", "a\n1,2\n", "a,b\n1\n", "a,b\n\"1,2\"\n",
        "a,b\r\n1,2\r\n3\r\n4,5\r\n",
    })
    void unevenRows(String csv)
    {
        var failure = assertThrows(IOException.class, () -> read(csv));
        assertTrue(failure.getMessage().contains(" on line "), failure.getMessage());
        assertThrows(IOException.class, () -> FlowDataFrame.readCsv().transform(new OneByOne(csv)));
    }

    @Test
    void theLineOfAnUnevenRow()
    {
        assertEquals("the CSV has 1 values on line 5, and 2 on the first line", assertThrows(IOException.class, () -> read("a,b\n\"x\n\ny\",1\n2\n3,4\n")).getMessage());
        assertEquals("the CSV has 3 values on line 2, and 2 on the first line", assertThrows(IOException.class, () -> read("a,b\n1,2,3")).getMessage());
    }

    @Test
    void refused()
    {
        assertThrows(Exception.class, () -> read("a,b\n\"1,2\n3,4\n"));
        assertThrows(Exception.class, () -> read("a,b\n\"1\"x,2\n"));
        for (var amount : List.of("x", "1.5", "", "99999999999999999999"))
            assertThrows(Exception.class, () -> FlowDataFrame.readCsv(Csv.loader().longCol("amount")).transform(in("id,amount\n1," + amount + "\n")));
        assertThrows(Exception.class, () -> FlowDataFrame.readCsv(Csv.loader().longCol("amount")).transform(in("id,cents\n1,5\n")));
        for (var text : List.of("id,name\n1,café\n", "id,name\n1,2\n".repeat(10_000) + "1,é"))
            assertThrows(MalformedInputException.class, () -> FlowDataFrame.readCsv().transform(new ByteArrayInputStream(text.getBytes(StandardCharsets.ISO_8859_1))));
    }

    @ParameterizedTest @EnumSource
    void droppedConnection(Runner runner)
    {
        for (int size : new int[] {0, 1, 1_000, 200_000})
        {
            var table = Flow.<InputStream>from(() -> new SequenceInputStream(in("id,n\n" + "1,2\n".repeat(size)), new Dropped()))
                .pipe(FlowDataFrame.readCsv())
                .collect()
            ;
            var failure = assertThrows(RunException.class, () -> runner.run(table));
            assertEquals("connection reset", assertInstanceOf(IOException.class, failure.getCause()).getMessage());
        }
    }

    /* Whatever the text, it is read as another parser does, or refused if some row isn't as wide as the first */
    @Test
    void neverOtherRows() throws Exception
    {
        var random = new Random(20261223);
        int read = 0;
        for (int i = 0; i < 100_000; i++)
        {
            var csv = "a,b\n" + text(random, List.of("x", "1", ",", ",", "\n", "\n", "\r\n", "\r", "\"", "\"", " ", "#", "é"), 14);
            var expected = new ArrayList<List<?>>();
            try (var parser = CSVFormat.DEFAULT.parse(new StringReader(csv))) {
                parser.forEach(record -> expected.add(record.toList()));
            }
            catch (UncheckedIOException _) {
                assertThrows(Exception.class, () -> read(csv), csv);
                continue;
            }
            /* DFLib refuses spaces after a closing quote, which the other parser leaves out */
            boolean refused = SPACES_AFTER_A_QUOTE.matcher(csv).find();
            if (expected.stream().anyMatch(row -> row.size() != 2))
                assertThrows(Exception.class, () -> read(csv), csv);
            else {
                try {
                    assertEquals(expected, rows(read(csv)), csv);
                    read++;
                }
                catch (IllegalStateException e) {
                    assertTrue(refused, () -> csv + ": " + e);
                }
            }
        }
        assertTrue(read > 5_000, read + " texts were read");
    }

    @Test
    void anyTextComesBack() throws Exception
    {
        var random = new Random(20261223);
        for (int i = 0; i < 20_000; i++)
        {
            var texts = Stream.generate(() -> text(random, List.of("a", "é", " ", ",", "\"", "\n", "\r", "#", "NA", "\\", "\t", "😀", "\uFEFF"), 5)).limit(6).toList();
            var table = DataFrame.byColumn("a", "b").of(Series.ofIterable(texts.subList(0, 3)), Series.ofIterable(texts.subList(3, 6)));
            assertEquals(rows(table), rows(FlowDataFrame.readCsv().transform(new ByteArrayInputStream(FlowDataFrame.writeCsv().transform(table)))));
        }
    }

    @Test
    void requireColumns() throws Exception
    {
        var table = DataFrame.foldByRow("id", "cents").of("1", 5);
        assertEquals(table, FlowDataFrame.requireColumns("cents").transform(table));
        var failure = assertThrows(IllegalArgumentException.class, () -> FlowDataFrame.requireColumns("id", "amount", "at").transform(table));
        assertEquals("missing columns [amount, at] in [id, cents]", failure.getMessage());
    }

    /* The branches read the table at the same time, and it stays as it was */
    @ParameterizedTest @EnumSource
    void branches(Runner runner) throws Exception
    {
        var table = Flow.<InputStream>from(() -> in("id,n\na,1\nb,2\nc,3\n"))
            .pipe(FlowDataFrame.readCsv(Csv.loader().longCol("n")))
            .pipe(all -> all.cols("upper").merge($str("id").mapVal(String::toUpperCase)).materialize())
        ;
        var large = table.pipe(all -> all.rows($long("n").gt(1)).select().materialize());
        var twice = table.pipe(all -> all.cols("n").merge($long("n").mul(2)).materialize());
        var both = large.join(twice, (l, t) -> List.of(rows(l), rows(t))).join(table, (l, all) -> List.of(l.get(0), l.get(1), rows(all))).collect();
        for (int i = 0; i < 200; i++)
            assertEquals(List.of(
                List.of(List.of("id", "n", "upper"), List.of("b", 2L, "B"), List.of("c", 3L, "C")),
                List.of(List.of("id", "n", "upper"), List.of("a", 2L, "A"), List.of("b", 4L, "B"), List.of("c", 6L, "C")),
                List.of(List.of("id", "n", "upper"), List.of("a", 1L, "A"), List.of("b", 2L, "B"), List.of("c", 3L, "C"))
            ), runner.run(both).get(both));
    }

    private static DataFrame read(String csv) throws Exception
    {
        return FlowDataFrame.readCsv().transform(in(csv));
    }

    private static InputStream in(String text)
    {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void aRowIsAMapAndBack() throws Exception
    {
        var orders = List.of(Map.of("id", "a", "amount", 5L), Map.of("id", "b"));
        var table = FlowDataFrame.ofMaps().transform(orders);
        assertEquals(2, table.height());

        var rows = FlowDataFrame.rows(FlowDataFrame::asMap).transform(table.cols("id", "amount").select());
        assertEquals(Next.item(Map.of("id", "a", "amount", 5L)), rows.next());
        assertEquals("{id=b, amount=null}", assertInstanceOf(Next.Item.class, rows.next()).value().toString());
        assertEquals(0, FlowDataFrame.ofMaps().transform(List.of()).width());
    }

    @Test
    void theTablesOfAStreamAreOne() throws Exception
    {
        var first = DataFrame.foldByRow("site", "edits").of("en", 3, "fr", 2);
        var second = DataFrame.foldByRow("site", "bots").of("fr", 1);
        assertEquals(
            List.of(List.of("site", "edits", "bots"), Arrays.asList("en", 3, null), Arrays.asList("fr", 2, null), Arrays.asList("fr", null, 1)),
            rows(FlowDataFrame.concat().accumulate(List.of(first, second)))
        );
        assertThrows(InterruptionException.class, () -> FlowDataFrame.concat().accumulate(List.of()));
    }

    /* A column that they are joined on has the value of the table that has the row */
    @Test
    void theColumnsOfAJoinAreThereOnce() throws Exception
    {
        var sales = DataFrame.foldByRow("day", "sku", "sold").of("mon", "a", 5, "mon", "b", 3);
        var stock = DataFrame.foldByRow("sku", "day", "left").of("a", "mon", 9, "c", "mon", 1);

        assertEquals(List.of(List.of("day", "sku", "sold", "left"), List.of("mon", "a", 5, 9)), rows(FlowDataFrame.join(JoinType.inner, "day", "sku").transform(sales, stock)));
        var all = rows(FlowDataFrame.join(JoinType.full, "sku", "day").transform(sales, stock));
        assertEquals(List.of("day", "sku", "sold", "left"), all.getFirst());
        assertEquals(Set.of(Arrays.asList("mon", "a", 5, 9), Arrays.asList("mon", "b", 3, null), Arrays.asList("mon", "c", null, 1)), Set.copyOf(all.subList(1, all.size())));
        assertEquals(2, FlowDataFrame.join(JoinType.left, "sku").transform(sales, stock).height());
        assertThrows(IllegalArgumentException.class, () -> FlowDataFrame.join(JoinType.left));
    }

    private static Generator<Integer> numbers(int count)
    {
        var numbers = IntStream.range(0, count).iterator();
        return () -> numbers.hasNext() ? Next.item(numbers.next()) : Next.end();
    }

    private static String text(Random random, List<String> bits, int max)
    {
        return random.ints(random.nextInt(max + 1), 0, bits.size()).mapToObj(bits::get).collect(Collectors.joining());
    }

    /* The header, then the rows */
    private static List<List<?>> rows(DataFrame table)
    {
        var rows = new ArrayList<List<?>>();
        rows.add(List.of(table.getColumnsIndex().toArray()));
        for (int i = 0; i < table.height(); i++)
            rows.add(values(table, i));
        return rows;
    }

    private static List<?> values(DataFrame table, int row)
    {
        return Arrays.asList(IntStream.range(0, table.width()).mapToObj(column -> table.getColumn(column).get(row)).toArray());
    }

    /* A stream that gives a byte at a time, as a slow connection may */
    private static final class OneByOne extends ByteArrayInputStream
    {
        private OneByOne(String text)
        {
            super(text.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public synchronized int read(byte[] buffer, int offset, int length)
        {
            return super.read(buffer, offset, Math.min(1, length));
        }
    }

    /* A connection that is lost once what comes before it was read */
    private static final class Dropped extends InputStream
    {
        @Override
        public int read() throws IOException
        {
            throw new IOException("connection reset");
        }
    }
}
