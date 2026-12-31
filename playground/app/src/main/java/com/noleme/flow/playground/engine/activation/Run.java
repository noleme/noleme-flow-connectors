package com.noleme.flow.playground.engine.activation;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.ParallelOptions;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.compiler.RunningFlow;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.graph.OpenConnections;
import com.noleme.flow.connect.module.item.Failed;
import com.noleme.flow.connect.module.run.StepPath;
import com.noleme.flow.io.output.Output;
import com.noleme.flow.listener.FlowListener;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Asked;
import com.noleme.flow.playground.engine.activation.outcome.Outcome;
import com.noleme.flow.playground.engine.activation.outcome.Outcome.Kept;
import com.noleme.flow.playground.engine.activation.outcome.Values;
import com.noleme.flow.playground.engine.activation.value.ValueStore.Room;
import com.noleme.flow.playground.engine.activation.watch.ActivationLog;
import com.noleme.flow.playground.engine.activation.watch.ActivationLog.News;
import com.noleme.flow.playground.engine.activation.watch.LogCapture;
import com.noleme.flow.playground.engine.activation.watch.Meters;
import com.noleme.flow.playground.engine.library.LibraryFinder;
import com.noleme.flow.playground.engine.measure.Measures;
import com.noleme.flow.playground.engine.measure.store.MeasureStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One run of a flow, from its start to its end. The flow has a thread of its own, and the one that calls {@link #follow} writes what it tells: an
 * interruption of the flow can't reach that.
 * <p>
 * The database can go away meanwhile. The flow goes on, what it tells waits, and the run is over once its end is written.
 */
final class Run
{
    private final Work work;
    private final Stores stores;
    private final Room room;
    private final SchedulerProperties properties;
    private final Instant start = Instant.now();
    private final ActivationLog log;
    private final Meters meters;
    private final FlowListener server;
    private final FutureTask<Result> flow = new FutureTask<>(() -> LibraryFinder.call(this::run));
    private final Thread thread;
    private final AtomicReference<Reason> stopped = new AtomicReference<>();
    /* Once its steps can run */
    private volatile Optional<Going> going = Optional.empty();
    private final CompletableFuture<Result> answer = new CompletableFuture<>();
    /* These are only for the thread that follows it */
    private long seq = 1;
    private Optional<News> untold = Optional.empty();
    private boolean isWritten = true;
    private boolean isServerStopping;

    private static final Duration PAUSE = Duration.ofSeconds(1);
    /* As many times as the end can be refused by a database that answers, before it is told without what the run gave */
    private static final int REFUSALS = 3;
    private static final Logger logger = LoggerFactory.getLogger(Run.class);

    /** @param server is told of its steps too, for the metrics of all the runs */
    Run(Work work, Stores stores, Room room, SchedulerProperties properties, HistoryProperties history, FlowListener server)
    {
        this.work = work;
        this.stores = stores;
        this.room = room;
        this.properties = properties;
        this.log = new ActivationLog(room, history);
        this.meters = new Meters(work.asked().flow());
        this.server = server;
        this.thread = Thread.ofVirtual().name("run-" + this.id()).unstarted(this.flow);
    }

    String id()
    {
        return this.work.asked().id();
    }

    Origin origin()
    {
        return this.work.asked().origin();
    }

    /** Its name. Empty if it was never saved. */
    Optional<String> flow()
    {
        return this.work.asked().name();
    }

    ActivationLog log()
    {
        return this.log;
    }

    /** How it ended. Only once it's followed to its end. */
    State state()
    {
        return this.answer.resultNow().state();
    }

    /** Up to now. */
    Measures measures()
    {
        return new Measures(this.id(), this.work.asked().flow(), this.start, this.log.progress(), this.meters.read());
    }

    /** True if only someone, or the server, ends it. */
    boolean isEndless()
    {
        return this.going.filter(Going::isEndless).isPresent();
    }

    /** Has it finish what it took, and take nothing more: it then succeeds. It is stopped if it took nothing yet. */
    void end(Reason reason)
    {
        this.going.ifPresentOrElse(one -> {
            this.log.ends(reason.why());
            one.flow().end();
        }, () -> this.stop(reason));
    }

    /** Cuts what it does. Asked for once: the first reason is the one that is told. */
    void stop(Reason reason)
    {
        this.stopped.compareAndSet(null, reason);
        this.thread.interrupt();
    }

    /**
     * What it ended with, for who waits for that. It can come before the end is written, if the database is away.
     *
     * @return empty if it takes more than that. The run goes on
     */
    Optional<Result> within(Duration most) throws InterruptedException
    {
        try {
            return Optional.of(this.answer.get(most.toMillis(), TimeUnit.MILLISECONDS));
        }
        catch (TimeoutException _) {
            return Optional.empty();
        }
        catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    /** Runs the flow to its end, and writes that. Nothing runs if someone was faster to stop it. */
    void follow()
    {
        try {
            if (this.isStarted())
                this.end(this.stopped.get() == null ? this.followed() : this.explained(Result.STOPPED));
        }
        /* An error too: the flow would go on alone, and nobody could stop it */
        catch (RuntimeException | Error e) {
            logger.error("The activation {} can't be followed", this.id(), e);
            this.thread.interrupt();
            this.end(Result.unwritable(e));
        }
        finally {
            this.answer.complete(this.isServerStopping ? new Result(State.LOST, Outcome.NONE, Optional.empty(), false) : Result.STOPPED);
        }
    }

    /** False if it doesn't wait any more, or if the server stops before the database answers: the next one finds it. */
    private boolean isStarted()
    {
        do {
            try {
                boolean isStarted = this.stores.activations().start(this.id());
                this.isWritten = true;
                return isStarted;
            }
            catch (RuntimeException e) {
                this.unwritten("The start", e);
            }
        }
        while (this.isPatient());
        return false;
    }

    private Result followed()
    {
        this.thread.start();
        long start = System.nanoTime();
        long measured = start;
        long looked = start;
        for (boolean isOver = false; !isOver; )
        {
            isOver = this.ended();
            /* The time that it is held back for doesn't count */
            if (this.log.waits())
                start += System.nanoTime() - looked;
            looked = System.nanoTime();
            long taken = System.nanoTime() - start;
            if (!isOver && this.work.longest().filter(longest -> taken > longest.toNanos()).isPresent())
                this.stopped.compareAndSet(null, Reason.TOO_LONG);
            /* What a step or a driver calls may forget an interruption: it has another one, as long as it goes on */
            if (!isOver && this.stopped.get() != null)
                this.thread.interrupt();
            this.tell();
            if (!isOver && System.nanoTime() - measured > this.properties.metricsWriteInterval().toNanos())
            {
                measured = System.nanoTime();
                this.measure();
            }
        }
        return this.explained(this.flow.resultNow());
    }

    /** Waits a little for it. */
    private boolean ended()
    {
        try {
            return this.thread.join(this.properties.logWriteInterval());
        }
        catch (InterruptedException _) {
            /* The server is stopping, and stops the flow too: its end is still to be written */
            this.isServerStopping = true;
            return false;
        }
    }

    /** With why it was stopped, unless someone asked for it. */
    private Result explained(Result result)
    {
        if (result.state() != State.STOPPED)
            return result;
        return switch (this.stopped.get()) {
            case ASKED, CHANGED -> result;
            case SERVER -> new Result(State.LOST, result.outcome(), Optional.empty(), false);
            case TOO_LONG -> new Result(State.FAILED, result.outcome().because("It ran for more than " + this.work.longest().orElseThrow().toString().substring(2).toLowerCase(Locale.ROOT) + ", the most that " + (this.origin() == Origin.CALL ? "a call" : "a run") + " can take here"), Optional.empty(), true);
        };
    }

    /** Writes how it ended, as soon as the database takes that. If the server stops before, the next one takes the run for a lost one. */
    private void end(Result result)
    {
        var told = result;
        int refusals = 0;
        do {
            this.tell();
            this.measure();
            try {
                this.stores.activations().end(this.id(), told.state(), told.outcome());
                this.answer.complete(told);
                return;
            }
            catch (RuntimeException | Error e) {
                this.unwritten("The end", e);
                /* Whoever waits for what it gave can have that */
                this.answer.complete(result);
                if (this.stores.activations().isWritable() && ++refusals == REFUSALS)
                    told = Result.unwritable(e);
            }
        }
        while (this.isPatient());
    }

    /** What it told since the last time. What can't be written goes first, the next time. */
    private void tell()
    {
        try {
            this.writeUntold();
            this.untold = this.log.news();
            this.writeUntold();
        }
        catch (RuntimeException e) {
            this.unwritten("The log", e);
        }
    }

    private void writeUntold()
    {
        if (this.untold.isEmpty())
            return;
        this.stores.activations().tell(this.id(), this.seq, Formats.JSON.writeValueAsString(this.untold.get()));
        this.seq++;
        this.untold = Optional.empty();
        this.isWritten = true;
    }

    /** A run goes on, and ends as it should, even if the place for its measures doesn't answer. */
    private void measure()
    {
        try {
            this.stores.measures().keep(this.measures());
        }
        catch (RuntimeException e) {
            this.unwritten("What was measured", e);
        }
    }

    /** Once for a database that is away, however many times it is asked. */
    private void unwritten(String what, Throwable cause)
    {
        if (this.isWritten)
            logger.warn("{} of the activation {} can't be written: it is tried again", what, this.id(), cause);
        this.isWritten = false;
    }

    /** Waits before another try. False if the server is stopping. */
    private boolean isPatient()
    {
        if (this.isServerStopping)
            return false;
        try {
            Thread.sleep(PAUSE);
            return true;
        }
        catch (InterruptedException _) {
            this.isServerStopping = true;
            return false;
        }
    }

    private Result run()
    {
        LogCapture.CURRENT.set(this.log);
        /* Those of a run stay, even if a connection can't be closed after it */
        Map<String, Kept> results = new LinkedHashMap<>();
        try {
            FlowListener all = event -> {
                this.log.on(event);
                this.meters.on(event);
                this.server.on(event);
            };
            try (var ready = this.work.ready().call()) {
                var checked = ready.flow();
                this.log.follow(checked.streams());
                var runtime = Flow.createParallel(
                    ParallelOptions.of(Concurrency.of(this.properties.maxConcurrentSteps())).withListener(all),
                    checked.build(ready.connections().and(FlowTypes.FLOW.with(this.log)))
                );
                var flow = runtime.start(checked.input());
                this.going = Optional.of(new Going(flow, !checked.endless().isEmpty()));
                var output = outputOf(flow);

                checked.results().forEach((name, step) -> {
                    if (output.has(name))
                        results.put(name, Values.kept(step, output.get(name), this.room));
                });
                return new Result(State.SUCCEEDED, this.log.outcome(List.of(), results), Optional.of(output), false);
            }
        }
        /* An error too, such as a class that is missing: a run without a result would look as if it never ended */
        catch (Throwable e) {
            if (e instanceof Error)
                logger.error("The activation {} ended with an error", this.id(), e);
            boolean isStopped = this.stopped.get() != null && (Thread.interrupted() || e.getCause() instanceof InterruptedException);
            var cause = e instanceof RunException && e.getCause() != null ? e.getCause() : e;
            var step = StepPath.stepOf(String.valueOf(e.getMessage()));
            return new Result(isStopped ? State.STOPPED : State.FAILED, this.log.outcome(List.of(new Problem(step, Optional.empty(), isStopped ? "It was stopped" : Failed.told(cause))), results), Optional.empty(), false);
        }
        finally {
            LogCapture.CURRENT.remove();
        }
    }

    /** The flow has a thread of its own, which each interruption of this one has to reach. Nothing of it runs any more after that. */
    private static Output outputOf(RunningFlow flow) throws RunException
    {
        boolean isInterrupted = false;
        try {
            while (true)
            {
                try {
                    return flow.output();
                }
                catch (InterruptedException _) {
                    isInterrupted = true;
                    flow.interrupt();
                }
            }
        }
        finally {
            if (isInterrupted)
                Thread.currentThread().interrupt();
        }
    }

    /** Why it has to stop before its end. */
    enum Reason
    {
        ASKED("Someone stopped this run"),
        CHANGED("The schedule of this flow changed"),
        TOO_LONG("This run takes too long"),
        SERVER("The server is stopping"),
        ;

        private final String why;

        Reason(String why)
        {
            this.why = why;
        }

        String why()
        {
            return this.why;
        }
    }

    private record Going(RunningFlow flow, boolean isEndless) {}

    /** Where it is written. */
    record Stores(ActivationStore activations, MeasureStore measures) {}

    /** @param longest how long it can take. Empty if it never has to end */
    record Work(Asked asked, Callable<Ready> ready, Optional<Duration> longest) {}

    /** A flow that is given its inputs, and the connections of its steps. Closing it closes what was opened for this run. */
    record Ready(Checked flow, OpenConnections connections, AutoCloseable own) implements AutoCloseable
    {
        @Override
        public void close() throws Exception
        {
            this.own.close();
        }
    }

    /** @param output what the flow gave, whole. Empty unless it succeeded */
    record Result(State state, Outcome outcome, Optional<Output> output, boolean isTooLong)
    {
        private static final Result STOPPED = new Result(State.STOPPED, Outcome.NONE, Optional.empty(), false);

        private static Result unwritable(Throwable cause)
        {
            return new Result(State.FAILED, Outcome.NONE.because("What it did can't be written: " + InvalidFlow.firstLine(cause)), Optional.empty(), false);
        }
    }
}
