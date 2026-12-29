package com.noleme.flow.playground.engine.activation.watch;

import com.noleme.flow.connect.micrometer.FlowMetrics;
import com.noleme.flow.listener.FlowEvent;
import com.noleme.flow.listener.FlowListener;
import com.noleme.flow.playground.engine.measure.Metrics;
import com.noleme.flow.playground.engine.measure.Metrics.Missed;
import com.noleme.flow.playground.engine.measure.Metrics.Ran;
import com.noleme.flow.playground.engine.measure.Metrics.Runs;
import com.noleme.flow.playground.engine.measure.Metrics.Spread;
import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Duration;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.DoubleStream;
import java.util.stream.Stream;

/**
 * What {@link FlowMetrics} measures of one run.
 */
public final class Meters implements FlowListener
{
    private final MeterRegistry registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, Clock.SYSTEM);
    private final FlowListener listener;

    /* From a microsecond to an hour, each a tenth longer than the one before. All runs have the same ones, to be added up */
    private static final double[] BUCKETS = DoubleStream.iterate(1_000, end -> end < 3.6e12, end -> Math.ceil(end * 1.1)).toArray();
    /* How long a timer remembers its longest time. Longer than a run can take, unless it is always active */
    private static final Duration REMEMBERED = Duration.ofDays(1);
    /* FlowTypes wraps each step in a slice named after it: "checked#1/valid", or "files#1/open objects#1/name" */
    private static final Pattern IN_STEP = Pattern.compile("([\\w-]+)#\\d+/(.+)");

    private record Place(String step, String node) {}

    public Meters(String flow)
    {
        this.registry.config().meterFilter(new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config)
            {
                return DistributionStatisticConfig.builder().serviceLevelObjectives(BUCKETS).expiry(REMEMBERED).build().merge(config);
            }
        });
        this.listener = FlowMetrics.of(this.registry, flow);
    }

    @Override
    public void on(FlowEvent event)
    {
        this.listener.on(event);
    }

    /** For a registry with several flows: the tag {@code step} is the step as the file names it, and {@code node} what runs in it. */
    public static MeterFilter byStep()
    {
        return new MeterFilter() {
            @Override
            public Meter.Id map(Meter.Id id)
            {
                /* A registry in another one maps what is mapped already */
                if (!id.getName().startsWith("noleme.flow.") || id.getTag("step") == null || id.getTag("node") != null)
                    return id;
                var step = IN_STEP.matcher(id.getTag("step"));
                return step.matches() ? id.withTags(Tags.of("step", step.group(1), "node", step.group(2))) : id.withTags(Tags.of("node", ""));
            }
        };
    }

    /** Up to that time. */
    public Metrics read()
    {
        return new Metrics(
            this.timers("noleme.flow.run").map(timer -> new Runs(timer.getId().getTag("error"), spread(timer))).toList(),
            this.timers("noleme.flow.wait").map(Meters::spread).findFirst(),
            Stream.concat(this.timers("noleme.flow.step"), this.timers("noleme.flow.generator"))
                .map(timer -> {
                    var place = place(timer);
                    return new Ran(place.step(), place.node(), timer.getId().getTag("outcome"), spread(timer));
                })
                .toList(),
            this.registry.find("noleme.flow.items.missed").counters().stream()
                .map(counter -> {
                    var place = place(counter);
                    return new Missed(place.step(), place.node(), counter.getId().getTag("reason"), (long) counter.count());
                })
                .toList()
        );
    }

    private Stream<Timer> timers(String name)
    {
        return this.registry.find(name).timers().stream();
    }

    private static Place place(Meter meter)
    {
        var name = meter.getId().getTag("step");
        var step = IN_STEP.matcher(name);
        return step.matches() ? new Place(step.group(1), step.group(2).replaceAll("#\\d+", "")) : new Place("", name);
    }

    private static Spread spread(Timer timer)
    {
        var values = timer.takeSnapshot();
        var buckets = new TreeMap<Long, Long>();
        long before = 0;
        /* Each of them counts those before it too */
        for (var bucket : values.histogramCounts())
        {
            long upTo = (long) bucket.count();
            if (upTo > before)
                buckets.put((long) bucket.bucket(), upTo - before);
            before = upTo;
        }
        return new Spread(values.count(), values.total(TimeUnit.MILLISECONDS), values.max(TimeUnit.MILLISECONDS), buckets);
    }
}
