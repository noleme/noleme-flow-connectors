package com.noleme.flow.connect.micrometer;

import com.noleme.flow.listener.FlowEvent;
import com.noleme.flow.listener.FlowListener;
import com.noleme.flow.listener.FlowRun;
import com.noleme.flow.listener.FlowStep;
import com.noleme.flow.listener.StepState;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.Timer;

import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.ToDoubleFunction;
import java.util.stream.Stream;

/**
 * Gives a Micrometer registry the metrics of a flow, for {@code withListener}: how long its runs and its steps take, how they
 * fail, and what its streams hold.
 * <p>
 * Runs with the same registry and the same flow add up, whichever runtime they belong to, and so do steps with the same name.
 * A step without a name only counts in {@code noleme.flow.wait} and {@code noleme.flow.run}.
 */
public final class FlowMetrics implements FlowListener
{
    private final MeterRegistry registry;
    private final Tags flow;
    private final Live live;
    private final Map<FlowStep, Timer> completed = new ConcurrentHashMap<>();
    private volatile Timer waits;

    /* A registry keeps the first gauge of a name, and holds what it reads weakly: all the instances made for a flow share that */
    private static final Map<MeterRegistry, Map<String, Live>> LIVE = new WeakHashMap<>();
    private static final Tag NO_ERROR = Tag.of("error", "none");

    private FlowMetrics(MeterRegistry registry, String flow)
    {
        this.registry = Objects.requireNonNull(registry, "registry cannot be null");
        this.flow = Tags.of("flow", Objects.requireNonNull(flow, "flow cannot be null"));
        synchronized (LIVE) {
            this.live = LIVE.computeIfAbsent(registry, _ -> new HashMap<>()).computeIfAbsent(flow, _ -> new Live());
        }
    }

    /**
     * @param flow the name of the flow, which every metric has as a tag: dashboards and alerts rely on it
     */
    public static FlowMetrics of(MeterRegistry registry, String flow)
    {
        return new FlowMetrics(registry, flow);
    }

    @Override
    public void on(FlowEvent event)
    {
        switch (event) {
            case FlowEvent.RunStarted(var run) -> {
                this.live.runs.add(run);
                run.steps().forEach(step -> step.name().ifPresent(name -> this.follow(step, this.flow.and("step", name))));
            }
            case FlowEvent.StepRan(_, var step, var waited, var took, var ending, var error) -> {
                waited.ifPresent(wait -> this.waits().record(wait));
                step.name().ifPresent(name -> this.timer(step, name, ending, error).record(took));
            }
            case FlowEvent.ItemMissed(_, var step, var reason) -> step.name().ifPresent(name -> this.missed(name, reason).increment());
            case FlowEvent.RunEnded(var run, var took, var error) -> {
                this.live.runs.remove(run);
                Timer.builder("noleme.flow.run")
                    .description("How long runs took")
                    .tags(this.flow.and(error(error)))
                    .register(this.registry)
                    .record(took)
                ;
            }
            /* The library may add events */
            default -> {}
        }
    }

    private Timer waits()
    {
        /* Not before something waited: nothing does in a pipeline. Several threads may register it, which gives them the same one */
        if (this.waits == null)
            this.waits = Timer.builder("noleme.flow.wait")
                .description("How long steps that could run waited for a place or a thread")
                .tags(this.flow)
                .register(this.registry)
            ;
        return this.waits;
    }

    private Timer timer(FlowStep step, String name, FlowEvent.Ending ending, Optional<Throwable> error)
    {
        if (ending != FlowEvent.Ending.COMPLETED)
            return this.register(step, name, ending, error);
        /* Nearly all of them, and looking a meter up by its tags takes longer than some steps */
        var timer = this.completed.get(step);
        return timer != null ? timer : this.completed.computeIfAbsent(step, _ -> this.register(step, name, ending, error));
    }

    private Timer register(FlowStep step, String name, FlowEvent.Ending ending, Optional<Throwable> error)
    {
        boolean isGenerator = step.kind() == FlowStep.Kind.GENERATOR;
        return Timer.builder(isGenerator ? "noleme.flow.generator" : "noleme.flow.step")
            .description(isGenerator ? "How long generators took to give an item, or to have none" : "How long steps ran")
            .tags(this.flow.and("step", name, "outcome", tag(ending)).and(error(error)))
            .register(this.registry)
        ;
    }

    private Counter missed(String name, FlowEvent.Reason reason)
    {
        return Counter.builder("noleme.flow.items.missed")
            .description("The items that aren't in a result they could have been in")
            .tags(this.flow.and("step", name, "reason", tag(reason)))
            .register(this.registry)
        ;
    }

    /**
     * Has the gauges of a step read the runs under way, each time they are asked.
     */
    private void follow(FlowStep step, Tags tags)
    {
        this.live.steps("noleme.flow.values", tags, (name, steps) -> Gauge.builder(name, this.live, live -> live.sum(steps, StepState::values))
            .description("How many of the values that a step gave are kept")
            .tags(tags)
            .register(this.registry)
        ).add(step);

        if (step.kind() != FlowStep.Kind.STEP)
        {
            this.followItems(step, tags.and("state", "running"), StepState::runningItems);
            this.followItems(step, tags.and("state", "waiting"), StepState::waitingItems);
        }
        if (step.isTimed())
        {
            var clock = this.registry.config().clock();
            this.live.steps("noleme.flow.lag", tags, (name, steps) -> TimeGauge.builder(name, this.live, TimeUnit.SECONDS, live -> live.lag(steps, clock.wallTime()))
                .description("How far a stream with a time is behind the clock")
                .tags(tags)
                .register(this.registry)
            ).add(step);
        }
    }

    private void followItems(FlowStep step, Tags tags, ToDoubleFunction<StepState> count)
    {
        this.live.steps("noleme.flow.items", tags, (name, steps) -> Gauge.builder(name, this.live, live -> live.sum(steps, count))
            .description("The items of a stream that aren't done")
            .tags(tags)
            .register(this.registry)
        ).add(step);
    }

    private static String tag(Enum<?> value)
    {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static Tag error(Optional<Throwable> error)
    {
        return error.map(Object::getClass)
            /* An anonymous class has no simple name */
            .map(type -> type.isAnonymousClass() ? type.getSuperclass() : type)
            .map(type -> Tag.of("error", type.getSimpleName()))
            .orElse(NO_ERROR)
        ;
    }

    private record Series(String metric, Tags tags) {}

    /**
     * What the gauges of a flow read. It mustn't hold the registry, which would then never leave {@link #LIVE}.
     */
    private static final class Live
    {
        /* Those under way only */
        private final Set<FlowRun> runs = ConcurrentHashMap.newKeySet();
        /* The steps that each gauge adds up: they have the same name, and were created by different lines */
        private final Map<Series, Set<FlowStep>> steps = new ConcurrentHashMap<>();

        /**
         * @param gauge registers the gauge, the first time
         * @return the steps that it adds up, to add one to
         */
        private Set<FlowStep> steps(String metric, Tags tags, BiConsumer<String, Set<FlowStep>> gauge)
        {
            return this.steps.computeIfAbsent(new Series(metric, tags), _ -> {
                Set<FlowStep> steps = ConcurrentHashMap.newKeySet();
                gauge.accept(metric, steps);
                return steps;
            });
        }

        private Stream<StepState> states(Set<FlowStep> steps)
        {
            return this.runs.stream().flatMap(run -> steps.stream().filter(run.steps()::contains).map(run::state));
        }

        private double sum(Set<FlowStep> steps, ToDoubleFunction<StepState> count)
        {
            return this.states(steps).mapToDouble(count).sum();
        }

        /**
         * @return the largest, in seconds; not a number if no item told its time
         */
        private double lag(Set<FlowStep> steps, long now)
        {
            return this.states(steps)
                .flatMap(state -> state.watermark().stream())
                .mapToDouble(watermark -> now / 1e3 - seconds(watermark))
                .max()
                .orElse(Double.NaN)
            ;
        }

        private static double seconds(Instant time)
        {
            return time.getEpochSecond() + time.getNano() / 1e9;
        }
    }
}
