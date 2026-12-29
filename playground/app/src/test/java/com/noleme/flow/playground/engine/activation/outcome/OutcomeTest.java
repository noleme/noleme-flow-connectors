package com.noleme.flow.playground.engine.activation.outcome;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.activation.outcome.Outcome.Kept;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutcomeTest
{
    /* A result starts with its first values, and a sample ends with the latest ones */
    @Test
    void whatIsLeftOutOfAListThatIsTooLarge()
    {
        var all = new Kept("step", 1_000, Formats.JSON.valueToTree(IntStream.range(0, 1_000).boxed().toList()), false, false);
        var part = new Outcome(List.of(), Map.of("all", all), Map.of("all", all), Map.of("all", all)).within(100);

        assertEquals(0, part.results().get("all").value().get(0).asInt());
        for (var latest : List.of(part.samples(), part.failures()))
        {
            var values = latest.get("all").value();
            assertTrue(latest.get("all").cut());
            assertTrue(values.size() > 20 && values.size() < 100, values.toString());
            assertEquals(999, values.get(values.size() - 1).asInt());
            assertEquals(1_000 - values.size(), values.get(0).asInt());
        }
        assertFalse(new Outcome(List.of(), Map.of(), Map.of("all", all), Map.of()).within(100_000).samples().get("all").cut());
    }
}
