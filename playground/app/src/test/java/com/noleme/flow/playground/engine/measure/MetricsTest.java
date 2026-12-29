package com.noleme.flow.playground.engine.measure;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.measure.Metrics.Missed;
import com.noleme.flow.playground.engine.measure.Metrics.Ran;
import com.noleme.flow.playground.engine.measure.Metrics.Runs;
import com.noleme.flow.playground.engine.measure.Metrics.Spread;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MetricsTest
{
    @Test
    void runsAreAddedUp()
    {
        var one = new Metrics(List.of(new Runs("none", ms(10, 1))), Optional.empty(), List.of(ran("a", 1), ran("b", 9)), List.of(new Missed("a", "x", "timeout", 2)));
        var other = new Metrics(List.of(new Runs("IOException", ms(20, 1))), Optional.of(ms(1, 4)), List.of(ran("a", 30)), List.of(new Missed("a", "x", "timeout", 3)));

        var both = Metrics.sum(List.of(one, other));
        assertEquals(List.of("none", "IOException"), both.runs().stream().map(Runs::error).toList());
        assertEquals(Optional.of(ms(1, 4)), both.waits());
        assertEquals(List.of("a", "b"), both.steps().stream().map(Ran::step).toList());
        assertEquals(new Spread(2, 31, 30, new TreeMap<>(Map.of(1_000_000L, 1L, 30_000_000L, 1L))), both.steps().getFirst().took());
        assertEquals(List.of(new Missed("a", "x", "timeout", 5)), both.missed());
    }

    @Test
    void mostTimesAreUnderThe95thPercentile()
    {
        var spread = new Spread(100, 595, 100, new TreeMap<>(Map.of(1_100_000L, 90L, 5_000_000L, 5L, 110_000_000L, 5L)));
        assertEquals(5, spread.p95());
        assertEquals(5.95, spread.mean());
        /* The end of a bucket can be over the longest time */
        assertEquals(1, new Spread(1, 1, 1, new TreeMap<>(Map.of(1_100_000L, 1L))).p95());
        /* Over the last bucket */
        assertEquals(9e9, new Spread(1, 9e9, 9e9, new TreeMap<>()).p95());
        assertEquals(0, new Spread(0, 0, 0, new TreeMap<>()).mean());
    }

    @Test
    void staysTheSameOnceWritten()
    {
        var metrics = new Metrics(List.of(new Runs("none", ms(10, 1))), Optional.of(ms(1, 2)), List.of(ran("a", 1)), List.of());
        assertEquals(metrics, Formats.JSON.readValue(Formats.JSON.writeValueAsString(metrics), Metrics.class));
    }

    private static Ran ran(String step, long took)
    {
        return new Ran(step, "value", "completed", ms(took, 1));
    }

    private static Spread ms(long each, long count)
    {
        return new Spread(count, each * count, each, new TreeMap<>(Map.of(each * 1_000_000, count)));
    }
}
