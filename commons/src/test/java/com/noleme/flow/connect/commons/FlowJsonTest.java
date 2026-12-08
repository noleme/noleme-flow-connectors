package com.noleme.flow.connect.commons;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.io.JsonEOFException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.Chunks;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowJsonTest
{
    private static final Order A = new Order("ada", 1_500, Instant.parse("2026-12-23T08:10:00Z"), Optional.of("late"));
    private static final Order B = new Order("bob", 200, Instant.parse("2026-12-23T08:50:00Z"), Optional.empty());
    private static final String JSON_A = "{\"customerId\":\"ada\",\"amount\":1500,\"at\":\"2026-12-23T08:10:00Z\",\"note\":\"late\"}";
    private static final String JSON_B = "{\"customerId\":\"bob\",\"amount\":200,\"at\":\"2026-12-23T08:50:00Z\",\"note\":null}";

    private final Opened opened = new Opened();

    /* Names, dates and optional values, as they are written by default */
    @ParameterizedTest @EnumSource
    void writesThenReads(Runner runner) throws Exception
    {
        var json = Flow.from(() -> List.of(A, B)).pipe(FlowJson.write());
        var text = json.pipe(String::new).collect();
        var streamed = json.open(this.opened.counting(ByteArrayInputStream::new)).pipe(FlowJson.parse(Order[].class)).collect();
        var bytes = json.pipe(FlowJson.parseBytes(Order[].class)).collect();

        var output = runner.run(text, streamed, bytes);
        assertEquals("[" + JSON_A + "," + JSON_B + "]", output.get(text));
        assertArrayEquals(new Order[]{A, B}, output.get(streamed));
        assertArrayEquals(new Order[]{A, B}, output.get(bytes));
        assertEquals(1, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @Test
    void namesThatTheTypeDoesNotHave() throws Exception
    {
        var order = JSON_B.replace("{", "{\"currency\":\"EUR\",");
        assertEquals(B, FlowJson.parseBytes(Order.class).transform(order.getBytes()));
        assertEquals("EUR", FlowJson.parse(JsonNode.class).transform(in(order)).get("currency").asText());
    }

    @ParameterizedTest @EnumSource
    void streamsValues(Runner runner) throws Exception
    {
        for (var json : List.of(JSON_A + "\n" + JSON_B + "\n", "[" + JSON_A + ",\n" + JSON_B + "]", JSON_A + JSON_B))
            assertEquals(List.of(A, B), this.values(runner, json, FlowJson.values(Order.class)));
        assertEquals(List.of(A), this.values(runner, JSON_A, FlowJson.values(Order.class)));
        for (var none : List.of("", "[]", " \n"))
            assertEquals(List.of(), this.values(runner, none, FlowJson.values(Order.class)));
        assertEquals(7, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @Test
    void valuesThatAreArrays() throws Exception
    {
        var arrays = FlowJson.values(int[].class).transform(in("[[1,2],[],[3]]"));
        assertArrayEquals(new int[]{1, 2}, ((Next.Item<int[]>) arrays.next()).value());
        assertArrayEquals(new int[]{}, ((Next.Item<int[]>) arrays.next()).value());
        assertArrayEquals(new int[]{3}, ((Next.Item<int[]>) arrays.next()).value());
        assertEquals(Next.end(), arrays.next());
    }

    /* Whatever comes before the failure went through already */
    @ParameterizedTest @EnumSource
    void valuesThatEndBadly(Runner runner)
    {
        assertInstanceOf(JsonEOFException.class, this.failure(runner, "[1,2"));
        assertInstanceOf(JsonParseException.class, this.failure(runner, "1\n2\noops"));
        assertInstanceOf(MismatchedInputException.class, this.failure(runner, "[1,\"two\"]"));
        assertInstanceOf(MismatchedInputException.class, this.failure(runner, "[1,2]\n[3]"));
        assertInstanceOf(JsonParseException.class, this.failure(runner, "[1,2]oops"));
        assertEquals(5, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    /* Parsed as one value, the second one would be lost */
    @ParameterizedTest @ValueSource(strings = {JSON_A + "\n" + JSON_B, JSON_A + "oops", "", "{\"customerId\":"})
    void whatIsNotOneValue(String json)
    {
        assertThrows(IOException.class, () -> FlowJson.parse(Order.class).transform(in(json)));
        assertThrows(IOException.class, () -> FlowJson.parseBytes(Order.class).transform(json.getBytes()));
    }

    @ParameterizedTest @EnumSource
    void otherReadersAndWriters(Runner runner) throws Exception
    {
        var mapper = new JsonMapper();
        var rows = new CsvMapper().readerFor(Row.class).with(CsvSchema.emptySchema().withHeader());
        assertEquals(List.of(new Row("a", 1), new Row("b", 2)), this.values(runner, "name,count\na,1\nb,2\n", FlowJson.values(rows)));
        assertEquals(List.of(), this.values(runner, "name,count\n", FlowJson.values(rows)));

        var yaml = Flow.from("a: 1\nb: 2\n"::getBytes).pipe(FlowJson.<Map<String, Integer>>parseBytes(new YAMLMapper().readerFor(new TypeReference<Map<String, Integer>>() {})));
        var indented = yaml.pipe(FlowJson.write(mapper.writerWithDefaultPrettyPrinter())).pipe(String::new).collect();
        assertEquals("{\n  \"a\" : 1,\n  \"b\" : 2\n}", runner.run(indented).get(indented).replace("\r", ""));

        var list = FlowJson.<List<Row>>parse(mapper.readerForListOf(Row.class)).transform(in("[{\"name\":\"a\",\"count\":1}]"));
        assertEquals(List.of(new Row("a", 1)), list);
    }

    /* The same steps, used by many items at once */
    @ParameterizedTest @EnumSource
    void sharedByItems(Runner runner) throws Exception
    {
        var parse = FlowJson.values(Row.class);
        var rows = Flow.stream(() -> new IterableGenerator<>(IntStream.range(0, 500).boxed().toList())).setMaxParallelism(16)
            .pipe(item -> List.of(new Row("x" + item, item), new Row("y" + item, item)))
            .pipe(FlowJson.write())
            .open(this.opened.counting(ByteArrayInputStream::new))
            .stream(parse)
            .accumulate((Collection<Row> all) -> List.copyOf(all))
            .accumulate((Collection<List<Row>> all) -> List.copyOf(all))
            .collect()
        ;
        assertEquals(IntStream.range(0, 500).mapToObj(item -> List.of(new Row("x" + item, item), new Row("y" + item, item))).toList(), runner.run(rows).get(rows));
        assertEquals(500, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @Test
    void readsAsItGoes() throws Exception
    {
        var in = new Chunks(Collections.nCopies(100_000, "{\"name\":\"a\",\"count\":1}\n".repeat(1_000).getBytes()), false);
        assertEquals(Next.item(new Row("a", 1)), FlowJson.values(Row.class).transform(in).next());
        assertTrue(in.given() < 10, () -> in.given() + " chunks were read");
    }

    private <T> List<T> values(Runner runner, String text, Transformer<InputStream, Generator<T>> values) throws RunException
    {
        var all = Flow.from(text::getBytes)
            .open(this.opened.counting(ByteArrayInputStream::new))
            .stream(values).setMaxParallelism(4)
            .accumulate((Collection<T> items) -> (List<T>) new ArrayList<>(items))
            .collect()
        ;
        return runner.run(all).get(all);
    }

    private Throwable failure(Runner runner, String json)
    {
        return assertThrows(RunException.class, () -> this.values(runner, json, FlowJson.values(Integer.class))).getCause();
    }

    private static InputStream in(String text)
    {
        return new ByteArrayInputStream(text.getBytes());
    }

    private record Order(String customerId, long amount, Instant at, Optional<String> note) {}

    private record Row(String name, int count) {}
}
