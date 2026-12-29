package com.noleme.flow.playground.engine.activation.outcome;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.activation.value.ValueStore.Room;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValuesTest
{
    @Test
    void whatFitsStaysAsItIs()
    {
        var value = json(Map.of("a", List.of(1, 2, 3)));
        assertSame(value, Values.cut(value, 100));
    }

    /* Each of them takes another number of bytes: one, two, two for its escape, and four for two chars */
    @Test
    void aTextLosesItsEnd()
    {
        for (var character : List.of("a", "é", "\"", "🌦"))
        {
            var part = within(json(character.repeat(10_000)), 1_000).asString();
            assertTrue(part.length() > 300 && part.endsWith(character + "…"), part);
        }
    }

    @Test
    void aListLosesItsEnd()
    {
        var part = within(json(IntStream.range(0, 1_000).boxed().toList()), 100);
        assertTrue(part.size() > 20, part.toString());
        assertEquals(part.size() - 1, part.get(part.size() - 1).asInt());

        /* One item is worth more than none */
        assertTrue(within(json(List.of("a".repeat(1_000), "b")), 100).get(0).asString().endsWith("a…"));
    }

    /* As a chart: its page tells how many rows there were */
    @Test
    void whatIsAroundAListStays()
    {
        var rows = Map.of("shown", Collections.nCopies(500, Map.of("x", 1)), "total", 500);
        var part = within(json(Map.of("type", "bars", "rows", rows)), 1_000);
        assertEquals("bars", part.path("type").asString());
        assertEquals(500, part.path("rows").path("total").asInt());
        assertTrue(part.path("rows").path("shown").size() > 50, part.toString());
    }

    /* Nothing tells which one matters */
    @Test
    void severalLargeFieldsAreAText()
    {
        assertTrue(within(json(Map.of("a", "a".repeat(1_000), "b", "b".repeat(1_000))), 500).asString().startsWith("{\""));
    }

    @Test
    void aFileIsReadAsAText()
    {
        assertEquals("a".repeat(5_000), Values.kept("step", "a".repeat(5_000).getBytes(StandardCharsets.UTF_8), new Room(10, 10, 10_000)).value().asString());
        var list = Values.kept("step", List.of(1, 2, 3), new Room(2, 2, 10_000));
        assertEquals("[1,2]", list.value().toString());
        assertEquals(3, list.seen());
    }

    private static JsonNode within(JsonNode value, int bytes)
    {
        var part = Values.cut(value, bytes);
        int size = part.toString().getBytes(StandardCharsets.UTF_8).length;
        assertTrue(size <= bytes, size + " bytes: " + part);
        return part;
    }

    private static JsonNode json(Object value)
    {
        return value instanceof String text ? JsonNodeFactory.instance.stringNode(text) : Formats.JSON.valueToTree(value);
    }
}
