package com.noleme.flow.playground.engine.activation;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.description.RunInput;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.graph.OpenConnections;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.connect.module.variable.VariableRegistry;
import com.noleme.flow.io.output.Output;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Asked;
import com.noleme.flow.playground.engine.activation.Run.Ready;
import com.noleme.flow.playground.engine.activation.Run.Reason;
import com.noleme.flow.playground.engine.activation.Run.Stores;
import com.noleme.flow.playground.engine.activation.Run.Work;
import com.noleme.flow.playground.engine.activation.outcome.Outcome;
import com.noleme.flow.playground.engine.activation.value.ValueStore;
import com.noleme.flow.playground.engine.activation.watch.LogCapture;
import com.noleme.flow.playground.engine.activation.watch.ServerMeters;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.measure.Measures;
import com.noleme.flow.playground.engine.measure.Measures.Progress;
import com.noleme.flow.playground.engine.measure.store.MeasureStore;
import com.noleme.flow.playground.engine.schedule.Schedule;
import com.noleme.flow.playground.engine.schedule.ScheduleStore;
import com.noleme.flow.playground.engine.schedule.When.Always;
import com.noleme.flow.playground.engine.setting.AppSettingStore;
import io.quarkus.runtime.ShutdownDelayInitiatedEvent;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.type.TypeReference;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The only place that starts flows. Whatever wants one to run asks here, and the activation tells how it goes.
 * <p>
 * shortcut: one server per database. A second one would take the running activations of the first for lost ones, until an
 * activation tells which server has it.
 */
@ApplicationScoped
public class Scheduler
{
    private final Flows flows;
    private final ActivationStore store;
    private final ScheduleStore schedules;
    private final ValueStore values;
    private final MeasureStore measures;
    private final AppSettingStore settings;
    private final SchedulerProperties properties;
    private final HistoryProperties history;
    private final ServerMeters meters;
    private final VariableRegistry variables;
    /* Each activation takes a place until it is over: what is over the limit waits there. Many that someone starts don't hold the schedules back */
    private final ThreadPoolExecutor places;
    private final ThreadPoolExecutor scheduled;
    /* Those that are always active would keep theirs from the others, and calls have a limit of their own */
    private final ExecutorService always = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("always-", 0).factory());
    private final ExecutorService calls = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("call-", 0).factory());
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("lost-runs").factory());
    /* All that this server has, whether they run or wait */
    private final Set<String> own = ConcurrentHashMap.newKeySet();
    private final Map<String, Run> running = new ConcurrentHashMap<>();

    /* The setting of the application that has them */
    private static final String LIMITS = "run-limits";
    private static final Duration LOOKS_EVERY = Duration.ofMinutes(1);
    /* For the ends of its runs to be written, once the server stops. The next start takes care of the others */
    private static final Duration LAST = Duration.ofSeconds(5);
    /* For a run that is stopped at its limit to tell how it ended */
    private static final Duration GRACE = Duration.ofSeconds(1);
    private static final Logger logger = LoggerFactory.getLogger(Scheduler.class);

    Scheduler(
        Flows flows,
        ActivationStore store,
        ScheduleStore schedules,
        ValueStore values,
        MeasureStore measures,
        AppSettingStore settings,
        SchedulerProperties properties,
        HistoryProperties history,
        ServerMeters meters,
        VariableRegistry variables
    ) {
        this.flows = flows;
        this.store = store;
        this.schedules = schedules;
        this.values = values;
        this.measures = measures;
        this.settings = settings;
        this.properties = properties;
        this.history = history;
        this.meters = meters;
        this.variables = variables;
        this.places = pool("activation-", properties.maxConcurrentRuns());
        this.scheduled = pool("scheduled-", properties.maxConcurrentScheduledRuns());
        for (var origin : Origin.values())
            meters.running(origin, () -> this.running(origin));
        meters.places(Origin.MANUAL, this.places);
        meters.places(Origin.SCHEDULED, this.scheduled);
    }

    private long running(Origin origin)
    {
        return this.running.values().stream().filter(run -> run.origin() == origin).count();
    }

    private static ThreadPoolExecutor pool(String name, int most)
    {
        return new ThreadPoolExecutor(most, most, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), Thread.ofVirtual().name(name, 0).factory());
    }

    void started(@Observes StartupEvent event)
    {
        java.util.logging.Logger.getLogger("").addHandler(new LogCapture());
        this.settings.find(LIMITS, RunLimits.class).ifPresent(this::apply);
        this.takeOver(Instant.now());
        this.clock.scheduleWithFixedDelay(this::look, LOOKS_EVERY.toMillis(), LOOKS_EVERY.toMillis(), TimeUnit.MILLISECONDS);
    }

    /* The connections are closed before the ShutdownEvent: whoever waits for a call is answered here */
    void stoppingSoon(@Observes ShutdownDelayInitiatedEvent event)
    {
        this.calls.shutdown();
        this.running.values().stream().filter(run -> run.origin() == Origin.CALL).forEach(run -> run.stop(Reason.SERVER));
    }

    void stopping(@Observes ShutdownEvent event) throws InterruptedException
    {
        this.clock.shutdownNow();
        var pools = List.of(this.places, this.scheduled, this.always, this.calls);
        pools.forEach(ExecutorService::shutdownNow);
        long end = System.nanoTime() + LAST.toNanos();
        this.running.values().forEach(run -> {
            if (run.isEndless())
                run.end(Reason.SERVER);
            else
                run.stop(Reason.SERVER);
        });
        await(pools, end - GRACE.toNanos());
        this.running.values().forEach(run -> run.stop(Reason.SERVER));
        await(pools, end);
        if (!this.running.isEmpty())
            logger.warn("{} activations don't stop", this.running.size());
    }

    private static void await(List<ExecutorService> pools, long end) throws InterruptedException
    {
        for (var pool : pools)
            pool.awaitTermination(end - System.nanoTime(), TimeUnit.NANOSECONDS);
    }

    private void look()
    {
        try {
            this.takeOver(Instant.now().minus(LOOKS_EVERY));
        }
        catch (RuntimeException e) {
            /* Thrown, it would stop the next looks */
            logger.error("The activations that no one follows can't be read: they are looked for again", e);
        }
    }

    /**
     * Takes care of what the database has, and this server hasn't: a former one had it, or an answer of the database was lost. What ran is over,
     * since nothing can resume it. What waits has its turn.
     *
     * @param before when the calls were asked for. Nobody waits for those any more
     */
    void takeOver(Instant before)
    {
        var lost = this.store.going(before).stream().filter(asked -> !this.own.contains(asked.id()) && this.store.lose(asked.id())).toList();
        lost.forEach(asked -> this.meters.ended(asked.name(), asked.origin(), State.LOST));
        var waiting = this.store.queued().stream().filter(asked -> !this.own.contains(asked.id())).toList();
        waiting.forEach(this::submit);
        if (!lost.isEmpty() || !waiting.isEmpty())
            logger.info("{} activations ran and nothing follows them: they are lost. {} waited, and will run", lost.size(), waiting.size());
    }

    /** Those of the activations that someone asks for. */
    public Places places()
    {
        return Places.of(this.places);
    }

    /** Those of the schedules, apart from the flows that are always active. */
    public Places scheduledPlaces()
    {
        return Places.of(this.scheduled);
    }

    /**
     * In place of what the configuration tells, for the next starts too. What runs goes on, even if there are fewer places than that. One at a
     * time: what applies is what is saved.
     */
    public synchronized void resize(RunLimits limits)
    {
        this.settings.set(LIMITS, limits);
        this.apply(limits);
    }

    private void apply(RunLimits limits)
    {
        resize(this.places, limits.manual());
        resize(this.scheduled, limits.scheduled());
        logger.info("An admin set how many runs can go on at once: {} that someone starts, and {} of the schedules", limits.manual(), limits.scheduled());
    }

    private static void resize(ThreadPoolExecutor pool, int most)
    {
        /* In that order: the core of a pool is never larger than the pool */
        if (most > pool.getMaximumPoolSize())
            pool.setMaximumPoolSize(most);
        pool.setCorePoolSize(most);
        pool.setMaximumPoolSize(most);
    }

    /**
     * Someone asks for it.
     *
     * @param yaml the text to run
     * @return what to follow it with
     * @throws RefusedActivation as {@link #check}, or if the flow is always active
     */
    public Activation ask(SavedFlow flow, String yaml, Map<String, String> inputs)
    {
        if (this.schedules.isAlwaysActive(flow.id()))
            throw new RefusedActivation(List.of(Problem.ofFlow("It is always active. Disable its schedule to run it yourself")));
        var now = ZonedDateTime.now();
        var given = this.check(flow, yaml, inputs, now);
        var id = this.store.ask(flow.id(), yaml, given, Origin.MANUAL, now);
        this.submit(new Asked(id, flow.id(), flow.name(), yaml, given, Origin.MANUAL, now));
        return this.store.find(id).orElseThrow();
    }

    /**
     * A program asks for it, and waits here for its end. It takes no place from the others: who asks has a limit of their own.
     *
     * @param id a new one, that the variables of the flow were told
     * @param checked the flow as it was last saved, with its inputs
     * @param connections those of its steps, which stay open
     * @param inputs those that it was given, as someone types them
     * @param moment the one that it was given
     * @param longest how long the run can take. The answer comes then, whether or not the flow can be stopped
     * @param onceOver called once nothing runs any more: before the answer, unless the flow can't be stopped. It can be called twice. Never, if this throws
     */
    public Called call(
        String id,
        SavedFlow flow,
        Checked checked,
        OpenConnections connections,
        Map<String, String> inputs,
        ZonedDateTime moment,
        Duration longest,
        Runnable onceOver
    ) {
        var given = given(checked.inputs(), inputs);
        this.store.ask(id, flow.id(), flow.yaml(), given, Origin.CALL, moment);
        this.own.add(id);
        var run = this.run(new Work(new Asked(id, flow.id(), flow.name(), flow.yaml(), given, Origin.CALL, moment), () -> new Ready(checked, connections, () -> {}), Optional.of(longest)));
        try {
            this.calls.submit(() -> {
                try {
                    this.follow(run);
                }
                finally {
                    onceOver.run();
                }
            });
        }
        catch (RejectedExecutionException _) {
            onceOver.run();
            return new Called(id, State.LOST, false, Optional.empty());
        }
        try {
            var end = run.within(longest.plus(GRACE));
            if (end.isPresent())
            {
                onceOver.run();
                return new Called(id, end.get().state(), end.get().isTooLong(), end.get().output());
            }
            run.stop(Reason.TOO_LONG);
            return new Called(id, State.FAILED, true, Optional.empty());
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            return new Called(id, State.LOST, false, Optional.empty());
        }
    }

    /**
     * The turn of a schedule: the flow runs as it was last saved, unless it still runs or waits. A flow that can't run has a run that
     * failed, for its history to tell it.
     *
     * @param turn the time that it was for
     */
    public void take(SavedFlow flow, Schedule schedule, Instant turn)
    {
        var origin = schedule.when() instanceof Always ? Origin.ALWAYS : Origin.SCHEDULED;
        var next = schedule.when().after(turn);
        var moment = turn.atZone(schedule.when().dayIn());
        var inputs = new HashMap<>(schedule.inputs());
        try {
            inputs.putAll(this.inputsOf(flow, schedule, moment));
            var given = this.check(flow, flow.yaml(), inputs, moment);
            this.schedules.take(schedule, next, flow.yaml(), given, origin, moment).ifPresentOrElse(id -> {
                if (origin == Origin.SCHEDULED)
                    this.meters.turn(Duration.between(turn, Instant.now()));
                this.submit(new Asked(id, flow.id(), flow.name(), flow.yaml(), given, origin, moment));
            }, this.meters::skipped);
        }
        catch (RefusedActivation e) {
            this.schedules.take(schedule, next, flow.yaml(), Formats.JSON.writeValueAsString(inputs), origin, moment).ifPresent(id -> {
                this.store.end(id, State.FAILED, new Outcome(e.problems(), Map.of(), Map.of(), Map.of()));
                this.meters.ended(flow.name(), origin, State.FAILED);
            });
        }
    }

    /**
     * Whether a turn of a schedule could run, before that is set.
     *
     * @throws RefusedActivation as {@link #ask}
     */
    public void check(SavedFlow flow, Schedule schedule, Instant turn)
    {
        var moment = turn.atZone(schedule.when().dayIn());
        this.check(flow, flow.yaml(), this.inputsOf(flow, schedule, moment), moment);
    }

    /** @throws RefusedActivation if one takes a variable that has no value, or that fails: a module can have its own */
    private Map<String, String> inputsOf(SavedFlow flow, Schedule schedule, ZonedDateTime moment)
    {
        try {
            return schedule.inputsAt(flow.at(moment), this.variables);
        }
        catch (RuntimeException e) {
            throw new RefusedActivation(List.of(Problem.ofFlow("the inputs of its schedule can't be filled: " + e.getMessage())));
        }
    }

    /**
     * What a run would be given: all the inputs, in JSON.
     *
     * @param inputs as someone typed them. One that is blank or missing takes its default
     * @param moment when it is for
     * @throws RefusedActivation if the text has problems, or if an input has no value, or one that is wrong for itself or for a
     *                           setting that takes it
     */
    private String check(SavedFlow flow, String yaml, Map<String, String> inputs, ZonedDateTime moment)
    {
        var checked = this.flows.check(flow.workspace(), yaml);
        if (!checked.problems().isEmpty())
            throw new RefusedActivation(checked.problems());
        try {
            var problems = this.flows.problems(this.flows.read(flow.workspace(), yaml).forRun(inputs, flow.asIfStarted(moment)));
            if (!problems.isEmpty())
                throw new RefusedActivation(problems);
        }
        catch (InvalidFlow e) {
            throw new RefusedActivation(e.problems());
        }

        return given(checked.inputs(), inputs);
    }

    /** With the defaults, for the history to tell what it ran with. */
    private static String given(List<RunInput> all, Map<String, String> inputs)
    {
        Map<String, String> given = new LinkedHashMap<>();
        for (var input : all)
        {
            var typed = inputs.getOrDefault(input.key(), "");
            var byDefault = input.schema().path("default");
            given.put(input.key(), !typed.isBlank() ? typed : byDefault.isContainer() ? byDefault.toString() : byDefault.asString());
        }
        return Formats.JSON.writeValueAsString(given);
    }

    /**
     * One that never ends finishes what it took, and succeeds. Any other is cut, as with {@link #cut}. A flow that is always active doesn't
     * start again after that.
     *
     * @return false if it is over already, or unknown
     */
    public boolean askToStop(String id)
    {
        return this.askToStop(id, run -> {
            if (run.isEndless())
                run.end(Reason.ASKED);
            else
                run.stop(Reason.ASKED);
        });
    }

    /** As {@link #askToStop}, without waiting for what it took. A step that ignores its interruption still runs to its end. */
    public boolean cut(String id)
    {
        return this.askToStop(id, run -> run.stop(Reason.ASKED));
    }

    private boolean askToStop(String id, Consumer<Run> how)
    {
        if (!this.store.askToStop(id))
            return false;
        this.schedules.holdAfter(id);
        Optional.ofNullable(this.running.get(id)).ifPresent(how);
        return true;
    }

    /** For a flow that is always active, whose schedule isn't the one of that run any more. It has a while to finish what it took. */
    public void replace(String id)
    {
        this.askToStop(id, run -> {
            run.end(Reason.CHANGED);
            this.clock.schedule(() -> run.stop(Reason.CHANGED), this.properties.endTimeout().toMillis(), TimeUnit.MILLISECONDS);
        });
    }

    /** Those of a flow that run or wait. The ones that wait come first: none of them takes the place that another leaves. */
    public void askToStopAll(String flow)
    {
        this.store.active(flow).forEach(one -> this.askToStop(one.id()));
    }

    /** Holds a stream of a run back, lets it go on or ends it. False if the run isn't going, or has no such stream. */
    public boolean pace(String id, String step, Pace pace)
    {
        return Optional.ofNullable(this.running.get(id)).map(one -> one.log().pace(step, pace)).orElse(false);
    }

    /** Up to now if it is running. Empty if nothing is kept of it. */
    public Optional<Measures> measures(String id)
    {
        return Optional.ofNullable(this.running.get(id)).map(Run::measures).or(() -> this.measures.find(id));
    }

    /** As {@link #measures}, for who asks often. */
    public Progress progress(String id)
    {
        return Optional.ofNullable(this.running.get(id)).map(one -> one.log().progress())
            .or(() -> this.measures.find(id).map(Measures::progress))
            .orElse(Progress.NONE);
    }

    /** What its samples saw up to now, with as much of each value as a run keeps. Empty if it isn't running. */
    public Optional<Outcome> outcome(String id)
    {
        return Optional.ofNullable(this.running.get(id)).map(one -> one.log().outcome().within(this.values.room().bytes()));
    }

    private void submit(Asked asked)
    {
        if (!this.own.add(asked.id()))
            return;
        var pool = switch (asked.origin()) {
            case MANUAL -> this.places;
            case SCHEDULED -> this.scheduled;
            case ALWAYS -> this.always;
            case CALL -> this.calls;
        };
        var longest = Optional.of(this.properties.timeout()).filter(_ -> asked.origin() != Origin.ALWAYS);
        long since = System.nanoTime();
        pool.submit(() -> {
            this.meters.waited(asked.origin(), Duration.ofNanos(System.nanoTime() - since));
            this.follow(this.run(new Work(asked, () -> this.ready(asked), longest)));
        });
    }

    private Run run(Work work)
    {
        return new Run(work, new Stores(this.store, this.measures), this.values.room(), this.properties, this.history, this.meters.follow(work.asked().name(), work.asked().origin()));
    }

    /** It is there before it starts: a stop that comes in between reaches it. */
    private void follow(Run run)
    {
        this.running.put(run.id(), run);
        long start = System.nanoTime();
        try {
            run.follow();
        }
        finally {
            this.running.remove(run.id());
            this.own.remove(run.id());
            var state = run.state();
            this.meters.ended(run.flow(), run.origin(), state);
            if (state == State.SUCCEEDED || state == State.FAILED)
                this.meters.took(run.flow(), run.origin(), Duration.ofNanos(System.nanoTime() - start));
        }
    }

    /** Reads the flow, and opens connections of its own. */
    private Ready ready(Asked asked)
    {
        var saved = this.flows.find(asked.flow()).orElseThrow();
        var flow = this.flows.read(saved.workspace(), asked.yaml()).forRun(Formats.JSON.readValue(asked.inputs(), new TypeReference<>() {}), saved.at(asked.moment()).started(asked.id(), Instant.now()));
        var connections = this.flows.connect(flow);
        return new Ready(flow, connections, connections);
    }

    /**
     * How a call ended.
     *
     * @param id that of its activation
     * @param state {@code LOST} if the server is stopping
     * @param isTooLong true if it took more than it could. A step that ignores its interruption may still run
     * @param output what the flow gave, whole. Empty unless it succeeded
     */
    public record Called(String id, State state, boolean isTooLong, Optional<Output> output) {}

    /** @param most how many can run at once */
    public record Places(int most, int running, int waiting)
    {
        private static Places of(ThreadPoolExecutor pool)
        {
            return new Places(pool.getMaximumPoolSize(), pool.getActiveCount(), pool.getQueue().size());
        }
    }
}
