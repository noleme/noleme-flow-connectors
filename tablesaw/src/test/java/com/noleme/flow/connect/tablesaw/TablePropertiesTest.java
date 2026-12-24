package com.noleme.flow.connect.tablesaw;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tech.tablesaw.api.ColumnType;
import tech.tablesaw.api.Table;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.noleme.flow.connect.tablesaw.ColumnProperties.column;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static tech.tablesaw.api.ColumnType.LOCAL_DATE;
import static tech.tablesaw.api.ColumnType.LOCAL_DATE_TIME;
import static tech.tablesaw.api.ColumnType.LONG;
import static tech.tablesaw.api.ColumnType.SKIP;
import static tech.tablesaw.api.ColumnType.STRING;

class TablePropertiesTest
{
    private static final Charset WINDOWS = Charset.forName("windows-1252");

    /* The file and the description that the tests of version 0.8 had. It counted one column less than there are, which didn't matter */
    private static final String OF_0_8 = """
        {
            "name": "Test dataset",
            "separator": ",",
            "has_header": true,
            "column_count": 4,
            "charset": "utf-8",
            "columns": [
                {"index": 0, "type": "LONG", "name": "column_a", "comment": "Column A"},
                {"index": 1, "type": "LONG", "name": "column_b", "comment": "Column B"},
                {"index": 2, "type": "STRING", "name": "column_c", "comment": "Column C"},
                {"index": 3, "type": "SKIP", "name": "column_d", "comment": "Column D"},
                {"index": 4, "type": "BOOLEAN", "name": "column_e", "comment": "Column E"}
            ]
        }
        """;

    @ParameterizedTest @EnumSource
    void aDescriptionOf08(Runner runner) throws Exception
    {
        var properties = Flow.from(() -> in(OF_0_8)).pipe(FlowJson.parse(TableProperties.class));
        var recipient = Flow.from(() -> in("a,b,c,d,e\n1,2,\"abcd\",true,false\n2,2,\"defg\",false,true\n"))
            .join(properties, (in, described) -> FlowTablesaw.readCsv(described).transform(in))
            .collect()
        ;
        var table = runner.run(recipient).get(recipient);
        assertEquals("Test dataset", table.name());
        assertEquals(List.of("column_a", "column_b", "column_c", "column_e"), table.columnNames());
        assertEquals(List.of(LONG, LONG, STRING, ColumnType.BOOLEAN), table.types());
        assertEquals(List.of(1L, 2L), table.longColumn("column_a").asList());
        assertEquals(List.of(false, true), table.booleanColumn("column_e").asList());
    }

    /* As French administrations publish them */
    @Test
    void byHeader() throws Exception
    {
        var properties = parse("""
            {
                "charset": "windows-1252",
                "separator": ";",
                "quote_char": "'",
                "columns": [
                    {"name": "city", "type": "STRING"},
                    {"header": "N° de dépôt", "name": "id", "type": "STRING"},
                    {"header": "Montant", "name": "amount", "type": "LONG"}
                ]
            }
            """);
        var csv = "N° de dépôt;Libellé;Montant;city\n007;'a;b';1500;'Saint-Étienne; Loire'\n";
        var table = FlowTablesaw.readCsv(properties).transform(new ByteArrayInputStream(csv.getBytes(WINDOWS)));
        assertEquals(List.of("id", "amount", "city"), table.columnNames());
        assertEquals("007", table.stringColumn("id").get(0));
        assertEquals("Saint-Étienne; Loire", table.stringColumn("city").get(0));
    }

    @Test
    void charset() throws Exception
    {
        var city = "id;city\n1;Orléans\n".getBytes(WINDOWS);
        assertThrows(MalformedInputException.class, () -> FlowTablesaw.readCsv(TableProperties.of()).transform(new ByteArrayInputStream(city)));
        var table = FlowTablesaw.readCsv(TableProperties.of().withCharset(WINDOWS), csv -> csv.separator(';')).transform(new ByteArrayInputStream(city));
        assertEquals("Orléans", table.stringColumn("city").get(0));
    }

    @Test
    void withoutHeader() throws Exception
    {
        var csv = "007,ada,x,1500\n008,bob,y,200\n";
        var table = read(TableProperties.of(column("cents", LONG).from(3), column("id", STRING).from(0)).withoutHeader(), csv);
        assertEquals(List.of("id", "cents"), table.columnNames());
        assertEquals(List.of("007", "008"), table.stringColumn("id").asList());
        assertEquals(List.of(1500L, 200L), table.longColumn("cents").asList());

        /* A row that is wider than the description says would be a mistake of either */
        assertRefused("contains 4 columns. 2 expected", TableProperties.of(column("name", STRING).from(1)).withoutHeader(), csv);
        assertEquals(List.of("name"), read(parse("{\"has_header\": false, \"column_count\": 4, \"columns\": [{\"index\": 1, \"name\": \"name\", \"type\": \"STRING\"}]}"), csv).columnNames());
        assertEquals(List.of("C0", "C1", "C2", "C3"), read(parse("{\"has_header\": false, \"column_count\": 4}"), csv).columnNames());
        assertRefused("column_count is missing", TableProperties.of().withoutHeader(), csv);
        var twice = assertThrows(IllegalArgumentException.class, () -> FlowTablesaw.readCsv(TableProperties.of(), format -> format.header(false)).transform(in(csv)));
        assertTrue(twice.getMessage().contains("withoutHeader()"), twice.getMessage());
    }

    /* Unless it's described, a column is left out. If none is, they're all there */
    @Test
    void columnsThatArentDescribed() throws Exception
    {
        assertEquals(List.of("id"), read(TableProperties.of(column("id", STRING), column("note", SKIP)), "note,id,other\nx,1,y\n").columnNames());
        assertEquals(List.of(STRING, STRING), read(parse("{}"), "id,amount\n007,5\n").types());
    }

    @Test
    void names() throws Exception
    {
        var swapped = read(TableProperties.of(column("a", LONG).from("b"), column("b", LONG).from("a")), "a,b\n1,2\n");
        assertEquals(List.of("b", "a"), swapped.columnNames());
        assertEquals(1L, swapped.longColumn("b").get(0));
        /* Without a name, a column has the one of the file */
        assertEquals(List.of("amount"), read(parse("{\"columns\": [{\"index\": 1, \"type\": \"LONG\"}]}"), "id,amount\n1,2\n").columnNames());
        assertEquals(List.of("amount"), read(parse("{\"columns\": [{\"header\": \"amount\", \"type\": \"LONG\"}]}"), "id,amount\n1,2\n").columnNames());
        assertRefused("duplicate name total", TableProperties.of(column("total", LONG).from("a"), column("total", LONG).from("b")), "a,b\n1,2\n");
    }

    /* Tablesaw gives the values of the first one, whichever is asked for */
    @Test
    void severalColumnsWithTheSameHeader() throws Exception
    {
        var csv = "id,total,total\n1,10,20\n";
        assertEquals(20L, read(TableProperties.of(column("second", LONG).from(2)), csv).longColumn("second").get(0));
        assertRefused("has to tell their index", TableProperties.of(column("total", LONG)), csv);
        assertEquals(List.of("id"), read(TableProperties.of(column("id", LONG)), csv).columnNames());
        assertRefused("several columns total-2", TableProperties.of(column("third", LONG).from(2)), "total,total,total-2\n1,2,3\n");
    }

    /* Read the American way otherwise, and nothing would tell */
    @Test
    void dates() throws Exception
    {
        var properties = TableProperties.of(column("at", LOCAL_DATE));
        assertEquals(LocalDate.of(2026, 4, 3), read(properties, "at\n2026-04-03\n").dateColumn("at").get(0));
        assertRefused("'03/04/2026' could not be parsed", properties, "at\n03/04/2026\n");
        var french = FlowTablesaw.readCsv(properties, csv -> csv.dateFormat(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        assertEquals(LocalDate.of(2026, 4, 3), french.transform(in("at\n03/04/2026\n")).dateColumn("at").get(0));
        assertThrows(Exception.class, () -> FlowTablesaw.readCsv(Map.of("at", LOCAL_DATE)).transform(in("at\n03/04/2026\n")));

        var times = TableProperties.of(column("at", LOCAL_DATE_TIME));
        for (var text : List.of("2026-04-03T10:05:00", "2026-04-03 10:05:00", "2026-04-03 10:05", "2026-04-03T10:05:00.000000"))
            assertEquals(LocalDateTime.of(2026, 4, 3, 10, 5), read(times, "at\n" + text + "\n").dateTimeColumn("at").get(0));
        assertRefused("could not be parsed", times, "at\n03/04/26 10:05\n");
    }

    @Test
    void refused()
    {
        assertRefused("missing columns [Montant] in [id, amount]", TableProperties.of(column("id", STRING), column("amount", LONG).from("Montant")), "id,amount\n1,2\n");
        assertRefused("missing columns [index 2] in [id, amount]", TableProperties.of(column("note", STRING).from(2)), "id,amount\n1,2\n");
        assertRefused("row 1 and column cents", TableProperties.of(column("cents", LONG)), "cents\nx\n");
        assertRefused("(3)", parse("{\"max_chars_per_column\": 3}"), "id\n12345\n");

        assertInvalid("not some by one and some by the other: [index 0, id]", () -> TableProperties.of(column("cents", LONG).from(0), column("id", STRING)));
        assertInvalid("need an index: [id]", () -> TableProperties.of(column("id", STRING)).withoutHeader());
        assertInvalid("described twice: [index 0, index 0]", () -> TableProperties.of(column("a", LONG).from(0), column("b", LONG).from(0)));
        assertInvalid("described twice: [a, a]", () -> TableProperties.of(column("a", LONG), column("b", LONG).from("a")));
        assertInvalid("TEXT is not a registered column type", () -> parse("{\"columns\": [{\"name\": \"a\", \"type\": \"TEXT\"}]}"));
        assertInvalid("type cannot be null", () -> parse("{\"columns\": [{\"name\": \"a\"}]}"));
        assertInvalid("needs a name, a header or an index", () -> parse("{\"columns\": [{\"type\": \"LONG\"}]}"));
        assertInvalid("either an index or a header: a", () -> parse("{\"columns\": [{\"type\": \"LONG\", \"index\": 0, \"header\": \"a\"}]}"));
    }

    /* Each value tells its row and its column, so a mix-up of any kind shows */
    @Test
    void anyDescriptionOfAnyFile() throws Exception
    {
        var random = new Random(20261224);
        for (int run = 0; run < 3_000; run++)
        {
            int width = 1 + random.nextInt(8);
            int rows = random.nextInt(4);
            boolean hasHeader = random.nextBoolean();
            boolean isByIndex = !hasHeader || random.nextBoolean();
            /* By index, some of the headers are the same */
            var headers = IntStream.range(0, width).mapToObj(i -> isByIndex && random.nextInt(3) == 0 ? "same" : "h" + i).toList();
            var csv = (hasHeader ? String.join(",", headers) + "\n" : "")
                + IntStream.range(0, rows).mapToObj(row -> IntStream.range(0, width).mapToObj(i -> "" + (row * 100 + i)).collect(Collectors.joining(",", "", "\n"))).collect(Collectors.joining());

            var places = new ArrayList<>(IntStream.range(0, width).boxed().toList());
            Collections.shuffle(places, random);
            var described = places.subList(0, 1 + random.nextInt(width));
            var columns = described.stream().map(i -> {
                var column = column("n" + i, i % 3 == 0 ? STRING : LONG);
                return isByIndex ? column.from(i) : column.from(headers.get(i));
            }).toArray(ColumnProperties[]::new);
            var properties = TableProperties.of(columns);
            if (!hasHeader)
                properties = parse("{\"has_header\": false, \"column_count\": " + width + ", \"columns\": [" + described.stream().map(i -> "{\"index\": " + i + ", \"name\": \"n" + i + "\", \"type\": \"" + (i % 3 == 0 ? "STRING" : "LONG") + "\"}").collect(Collectors.joining(",")) + "]}");

            var table = read(properties, csv);
            var expected = described.stream().sorted().toList();
            assertEquals(expected.stream().map(i -> "n" + i).toList(), table.columnNames(), csv);
            for (int i : expected)
                assertEquals(IntStream.range(0, rows).mapToObj(row -> "" + (row * 100 + i)).toList(), table.column("n" + i).asList().stream().map(String::valueOf).toList(), csv);
        }
    }

    private static Table read(TableProperties properties, String csv) throws Exception
    {
        return FlowTablesaw.readCsv(properties).transform(in(csv));
    }

    private static TableProperties parse(String json)
    {
        try {
            return FlowJson.parse(TableProperties.class).transform(in(json));
        }
        catch (Exception e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    private static void assertRefused(String why, TableProperties properties, String csv)
    {
        var message = assertThrows(Exception.class, () -> read(properties, csv)).getMessage();
        assertTrue(message.contains(why), message);
    }

    private static void assertInvalid(String why, Runnable description)
    {
        var message = assertThrows(IllegalArgumentException.class, description::run).getMessage();
        assertTrue(message.contains(why), message);
    }

    private static InputStream in(String text)
    {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
