package com.noleme.flow.playground.engine.activation.watch;

import com.noleme.flow.connect.micrometer.FlowMetrics;
import com.noleme.flow.listener.FlowListener;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.inject.Singleton;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * What the server measures of all its runs, for Prometheus. {@link Meters} is about one run, for the page.
 * <p>
 * Prometheus doesn't see that a counter grows if its first value is what it grew to: they are here at 0 before that, as far as possible.
 */
@Singleton
public final class ServerMeters
{
    private final MeterRegistry registry;
    private final Timer late;
    private final Counter skipped;

    private static final List<State> ENDS = Arrays.stream(State.values()).filter(State::isOver).toList();
    /* No flow can have that name */
    private static final String UNSAVED = "(unsaved)";
    /* Up to the longest that a run can take, by default. Each is a series, for each flow */
    private static final Duration[] BUCKETS = Stream.of("0.01S", "0.05S", "0.1S", "0.25S", "0.5S", "1S", "2.5S", "5S", "10S", "30S", "1M", "5M", "15M", "1H").map(end -> Duration.parse("PT" + end)).toArray(Duration[]::new);

    ServerMeters(MeterRegistry registry)
    {
        this.registry = registry;
        this.late = Timer.builder("playground.schedule.delay").description("How late the turns of the schedules were taken").register(registry);
        this.skipped = Counter.builder("playground.schedule.skipped").description("The turns that were skipped, as the flow still ran or waited").register(registry);
        for (var origin : Origin.values())
            ENDS.forEach(state -> this.ends(origin, state));
        this.looks(true);
        this.looks(false);
    }

    public void running(Origin origin, Supplier<Number> howMany)
    {
        Gauge.builder("playground.runs.running", howMany).description("The runs that go on").tag("origin", tag(origin)).register(this.registry);
    }

    public void places(Origin origin, ThreadPoolExecutor pool)
    {
        Gauge.builder("playground.runs.waiting", pool, it -> it.getQueue().size()).description("The runs that wait for a place").tag("origin", tag(origin)).register(this.registry);
        Gauge.builder("playground.runs.limit", pool, ThreadPoolExecutor::getMaximumPoolSize).description("How many runs can go on at once").tag("origin", tag(origin)).register(this.registry);
    }

    /**
     * A run is about to start.
     *
     * @param flow its name. Empty if it was never saved: its steps have no series then, and its runs count with those of the other ones
     * @return what to tell its steps to
     */
    public FlowListener follow(Optional<String> flow, Origin origin)
    {
        ENDS.forEach(state -> this.ends(flow, origin, state));
        this.duration(flow, origin);
        return flow.<FlowListener>map(name -> FlowMetrics.of(this.registry, name)).orElse(_ -> {});
    }

    public void waited(Origin origin, Duration waited)
    {
        Timer.builder("playground.run.wait").description("How long runs waited for a place").tag("origin", tag(origin)).register(this.registry).record(waited);
    }

    public void ended(Optional<String> flow, Origin origin, State state)
    {
        this.ends(origin, state).increment();
        this.ends(flow, origin, state).increment();
    }

    /** For one that wasn't stopped: how long those took tells nothing of the flow. */
    public void took(Optional<String> flow, Origin origin, Duration took)
    {
        this.duration(flow, origin).record(took);
    }

    /** @param late how long after its time */
    public void turn(Duration late)
    {
        this.late.record(late);
    }

    public void skipped()
    {
        this.skipped.increment();
    }

    /** The schedules are looked at each second. They are stuck if nothing comes here, and the database doesn't answer if it fails. */
    public void looked(boolean isOk, Duration took)
    {
        this.looks(isOk).record(took);
    }

    private Counter ends(Origin origin, State state)
    {
        return Counter.builder("playground.runs.ended").description("The runs that are over").tags("origin", tag(origin), "state", tag(state)).register(this.registry);
    }

    private Counter ends(Optional<String> flow, Origin origin, State state)
    {
        return Counter.builder("playground.flow.runs.ended").description("The runs of a flow that are over").tags("flow", flow.orElse(UNSAVED), "origin", tag(origin), "state", tag(state)).register(this.registry);
    }

    private Timer duration(Optional<String> flow, Origin origin)
    {
        return Timer.builder("playground.run.duration").description("How long the runs took that succeeded or failed").tags("flow", flow.orElse(UNSAVED), "origin", tag(origin)).serviceLevelObjectives(BUCKETS).register(this.registry);
    }

    private Timer looks(boolean isOk)
    {
        return Timer.builder("playground.schedule.look").description("How long it took to look at the schedules").tag("result", isOk ? "ok" : "failed").register(this.registry);
    }

    private static String tag(Enum<?> one)
    {
        return one.name().toLowerCase(Locale.ROOT);
    }
}
