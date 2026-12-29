package com.noleme.flow.playground.engine.measure;


import com.noleme.flow.connect.module.run.Pace;

import java.time.Instant;
import java.util.Map;

/**
 * What a run measured of itself. What it gave is in its outcome, and what it told in its log.
 *
 * @param at when the run started
 */
public record Measures(String activation, String flow, Instant at, Progress progress, Metrics metrics)
{
    /**
     * How far a run is.
     *
     * @param given how many values each output of each step gave
     * @param timings by step, for those that ran
     * @param paces of each stream that someone can hold back
     */
    public record Progress(Map<String, Map<String, Integer>> given, Map<String, Timing> timings, Map<String, Pace> paces)
    {
        public static final Progress NONE = new Progress(Map.of(), Map.of(), Map.of());
    }

    /**
     * When a step worked, in milliseconds since the start.
     *
     * @param from when it started for the first time
     * @param to when it ended for the last time, up to now
     * @param busy how long it ran, all its values together. Several at once make it longer than what is between the two
     * @param slowest the longest that it took for one value
     */
    public record Timing(double from, double to, double busy, double slowest)
    {
        public Timing and(Timing other)
        {
            return new Timing(Math.min(this.from, other.from), Math.max(this.to, other.to), this.busy + other.busy, Math.max(this.slowest, other.slowest));
        }
    }
}
