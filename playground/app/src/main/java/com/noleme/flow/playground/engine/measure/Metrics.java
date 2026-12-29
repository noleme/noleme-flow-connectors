package com.noleme.flow.playground.engine.measure;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonProperty.Access;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * How long things took and how often, in a run or in several of the same flow.
 *
 * @param waits how long steps that could run waited for a place
 * @param steps the longest in total first
 */
public record Metrics(List<Runs> runs, Optional<Spread> waits, List<Ran> steps, List<Missed> missed)
{
    /** @param error the class of what stopped them, or {@code none} */
    public record Runs(String error, Spread took) {}

    /**
     * @param node what ran in the step: the name of an output, or of a node of a slice
     * @param outcome such as {@code completed}, or {@code interrupted} for a value that goes no further
     */
    public record Ran(String step, String node, String outcome, Spread took) {}

    /** The items that aren't in a result they could have been in. */
    public record Missed(String step, String node, String reason, long count) {}

    /**
     * Times in milliseconds, which can be added to others.
     *
     * @param buckets how many took at most that long, in nanoseconds, and more than the bucket before. What is over the last one is only
     *                in {@code count}
     */
    public record Spread(long count, double total, double max, SortedMap<Long, Long> buckets)
    {
        @JsonProperty(access = Access.READ_ONLY)
        public double mean()
        {
            return this.count == 0 ? 0 : this.total / this.count;
        }

        /** Of the bucket that has it, the end: it can be a bit over the real one. */
        @JsonProperty(access = Access.READ_ONLY)
        public double p95()
        {
            long before = 0;
            for (var bucket : this.buckets.entrySet())
            {
                before += bucket.getValue();
                if (before >= 0.95 * this.count)
                    return Math.min(this.max, bucket.getKey() / 1e6);
            }
            return this.max;
        }

        private Spread and(Spread other)
        {
            var both = new TreeMap<>(this.buckets);
            other.buckets.forEach((end, count) -> both.merge(end, count, Long::sum));
            return new Spread(this.count + other.count, this.total + other.total, Math.max(this.max, other.max), both);
        }
    }

    public Metrics
    {
        steps = steps.stream().sorted(Comparator.comparingDouble((Ran ran) -> ran.took().total()).reversed()).toList();
    }

    /** All of them together. */
    public static Metrics sum(Collection<Metrics> all)
    {
        return new Metrics(
            sum(all.stream().flatMap(one -> one.runs.stream()), Runs::error, (a, b) -> new Runs(a.error, a.took.and(b.took))),
            all.stream().flatMap(one -> one.waits.stream()).reduce(Spread::and),
            sum(all.stream().flatMap(one -> one.steps.stream()), ran -> List.of(ran.step, ran.node, ran.outcome), (a, b) -> new Ran(a.step, a.node, a.outcome, a.took.and(b.took))),
            sum(all.stream().flatMap(one -> one.missed.stream()), missed -> List.of(missed.step, missed.node, missed.reason), (a, b) -> new Missed(a.step, a.node, a.reason, a.count + b.count))
        );
    }

    private static <T> List<T> sum(Stream<T> all, Function<T, Object> key, BinaryOperator<T> and)
    {
        Map<Object, T> byKey = all.collect(Collectors.toMap(key, Function.identity(), and, LinkedHashMap::new));
        return List.copyOf(byKey.values());
    }
}
