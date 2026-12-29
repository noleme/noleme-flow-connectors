package com.noleme.flow.playground.engine.schedule;

import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.activation.RefusedActivation;
import com.noleme.flow.playground.engine.activation.Scheduler;
import com.noleme.flow.playground.engine.activation.SchedulerProperties;
import com.noleme.flow.playground.engine.activation.watch.ServerMeters;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.schedule.When.Always;
import com.noleme.flow.playground.engine.schedule.When.Cron;
import com.noleme.flow.playground.engine.schedule.When.Every;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.interceptor.Interceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The flows that run by themselves. It looks again and again for those whose turn has come, and the {@link Scheduler} runs them.
 * <p>
 * When the next turn is stays in the database, and nothing is counted here: a server that was off finds what it missed.
 */
@ApplicationScoped
public class Schedules
{
    private final ScheduleStore store;
    private final ActivationStore activations;
    private final Flows flows;
    private final Scheduler scheduler;
    private final SchedulerProperties properties;
    private final ServerMeters meters;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("schedules").factory());

    private static final Duration LOOKS_EVERY = Duration.ofSeconds(1);
    /* As many failures in a row as it takes to reach the longest pause, and more */
    private static final Page.Wanted LATEST = new Page.Wanted(1, 20);
    private static final Logger logger = LoggerFactory.getLogger(Schedules.class);

    Schedules(ScheduleStore store, ActivationStore activations, Flows flows, Scheduler scheduler, SchedulerProperties properties, ServerMeters meters)
    {
        this.store = store;
        this.activations = activations;
        this.flows = flows;
        this.scheduler = scheduler;
        this.properties = properties;
        this.meters = meters;
    }

    /** After the scheduler: it takes the runs that it finds for those of a former server. */
    void started(@Observes @Priority(Interceptor.Priority.LIBRARY_AFTER) StartupEvent event)
    {
        this.clock.scheduleWithFixedDelay(this::look, 0, LOOKS_EVERY.toMillis(), TimeUnit.MILLISECONDS);
    }

    void stopping(@Observes ShutdownEvent event)
    {
        this.clock.shutdownNow();
    }

    public Optional<Schedule> find(String flow)
    {
        return this.store.find(flow);
    }

    public List<Schedule> all()
    {
        return this.store.all();
    }

    /**
     * What it would be, without setting it.
     *
     * @throws Conflict if the flow was never saved: there is no version of it to run
     * @throws RefusedActivation if it is on, and its runs would be refused
     */
    public Schedule check(SavedFlow flow, When when, Map<String, String> inputs, boolean isOn)
    {
        if (flow.version() == 0)
            throw new Conflict("Save this flow first: schedules run its last saved version");
        var now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var schedule = new Schedule(flow.id(), when, inputs, isOn, now, isOn ? when.after(now) : Optional.empty(), 0);
        if (isOn)
            this.scheduler.check(flow, flow.yaml(), schedule.inputsAt(now));
        return schedule;
    }

    /** In place of the one that the flow has, if any. As {@link #check} for what it refuses. */
    public Schedule set(SavedFlow flow, When when, Map<String, String> inputs, boolean isOn)
    {
        var schedule = this.check(flow, when, inputs, isOn);
        this.store.set(schedule);
        this.stopWhatIsAlwaysActive(flow.id());
        return schedule;
    }

    /**
     * A flow that is always active starts again, with what was saved. If its new text can't run, the former one goes on: it may be saved
     * before it is complete.
     */
    public void saved(SavedFlow flow)
    {
        var active = this.store.find(flow.id()).filter(Schedule::isAlwaysActive);
        if (active.isEmpty())
            return;
        try {
            this.set(flow, active.get().when(), active.get().inputs(), true);
        }
        catch (RefusedActivation _) {
            logger.info("The flow {} was saved with problems: its former version goes on", flow.id());
        }
    }

    public void remove(String flow)
    {
        this.store.remove(flow);
        this.stopWhatIsAlwaysActive(flow);
    }

    /** Its run never ends by itself, and has the inputs of the former schedule. */
    private void stopWhatIsAlwaysActive(String flow)
    {
        this.activations.active(flow).stream().filter(run -> run.origin() == Origin.ALWAYS).forEach(run -> this.scheduler.askToStop(run.id()));
    }

    /** The next times that it starts, as far as anyone can tell. */
    public List<Instant> next(Schedule schedule, int most)
    {
        if (schedule.when() instanceof Always)
            return schedule.isOn() ? this.startsAgain(schedule).stream().toList() : List.of();
        List<Instant> all = new ArrayList<>();
        for (var next = schedule.next(); next.isPresent() && all.size() < most; next = schedule.when().after(next.get()))
            all.add(next.get());
        return all;
    }

    private void look()
    {
        long start = System.nanoTime();
        boolean isOk = false;
        try {
            for (var schedule : this.store.on())
                this.take(schedule);
            isOk = true;
        }
        catch (RuntimeException e) {
            /* Thrown, it would stop the next looks */
            logger.error("The schedules can't be read", e);
        }
        finally {
            this.meters.looked(isOk, Duration.ofNanos(System.nanoTime() - start));
        }
    }

    private void take(Schedule schedule)
    {
        try {
            var now = Instant.now();
            var due = switch (schedule.when()) {
                case Cron _, Every _ -> schedule.next();
                case Always _ -> this.startsAgain(schedule);
            };
            if (due.isEmpty() || due.get().isAfter(now))
                return;
            var turn = schedule.when().last(due.get(), now);
            if (turn.isAfter(due.get()) && !(schedule.when() instanceof Always))
                logger.info("The flow {} missed its turns since {}: it runs for the last one, of {}", schedule.flow(), due.get(), turn);
            this.flows.find(schedule.flow()).ifPresent(flow -> this.scheduler.take(flow, schedule, turn));
        }
        catch (RuntimeException e) {
            logger.error("The turn of the flow {} can't be taken: it is tried again", schedule.flow(), e);
        }
    }

    private Optional<Instant> startsAgain(Schedule schedule)
    {
        return startsAgain(schedule.since(), this.activations.latest(Filter.of(schedule.flow()), LATEST).items(), this.properties.restartDelay(), this.properties.restartMaxDelay());
    }

    /**
     * When a flow that is always active starts again. Empty while it runs.
     *
     * @param latest its runs, the latest first
     * @param pause twice as long after each run in a row that fails soon
     * @param longest what the pause goes up to
     */
    static Optional<Instant> startsAgain(Instant since, List<Activation> latest, Duration pause, Duration longest)
    {
        if (latest.stream().anyMatch(run -> !run.state().isOver()))
            return Optional.empty();
        var own = latest.stream().filter(run -> !run.askedAt().isBefore(since)).toList();
        if (own.isEmpty())
            return Optional.of(since);
        long failures = own.stream().takeWhile(run -> run.state() == State.FAILED && Duration.between(run.askedAt(), run.endedAt().orElseThrow()).compareTo(longest) < 0).count();
        var longer = pause.multipliedBy(1L << failures);
        return own.getFirst().endedAt().map(end -> end.plus(longer.compareTo(longest) < 0 ? longer : longest));
    }
}
