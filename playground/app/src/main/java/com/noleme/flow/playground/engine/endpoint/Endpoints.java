package com.noleme.flow.playground.engine.endpoint;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.description.RunInput;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.Scheduler;
import com.noleme.flow.playground.engine.activation.Scheduler.Called;
import com.noleme.flow.playground.engine.activation.outcome.Values;
import com.noleme.flow.playground.engine.activation.value.ValueStore.Room;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Format;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Verb;
import com.noleme.flow.playground.engine.endpoint.FailedCall.Reason;
import com.noleme.flow.playground.engine.endpoint.KeptAnswers.Asked;
import com.noleme.flow.playground.engine.endpoint.ReadyFlows.Ready;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.schedule.ScheduleStore;
import io.quarkus.runtime.ShutdownEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;

/**
 * The flows that programs call. The {@link Scheduler} runs them, and each call waits for the end of its run.
 */
@ApplicationScoped
public class Endpoints
{
    private final EndpointStore store;
    private final ScheduleStore schedules;
    private final Flows flows;
    private final Scheduler scheduler;
    private final EndpointProperties properties;
    private final ReadyFlows ready;
    private final KeptAnswers answers;
    private final Semaphore places;

    /* A call is answered with all of its result, whatever the history of the run keeps of it */
    private static final Room WHOLE = new Room(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
    private static final Logger logger = LoggerFactory.getLogger(Endpoints.class);

    Endpoints(EndpointStore store, ScheduleStore schedules, Flows flows, Scheduler scheduler, EndpointProperties properties)
    {
        this.store = store;
        this.schedules = schedules;
        this.flows = flows;
        this.scheduler = scheduler;
        this.properties = properties;
        this.ready = new ReadyFlows(flows, properties.idleTimeout());
        this.answers = new KeptAnswers(properties.cacheMaxBytes());
        this.places = new Semaphore(properties.maxConcurrentCalls());
    }

    void stopping(@Observes ShutdownEvent event)
    {
        this.ready.close();
    }

    public Optional<Endpoint> find(String flow)
    {
        return this.store.find(flow);
    }

    public List<Endpoint> all()
    {
        return this.store.all();
    }

    /**
     * What it would be, without setting it.
     *
     * @throws Conflict if the flow was never saved: there is no version of it to run
     * @throws InvalidFlow if it is on, and no call could be answered, or if it can't keep its answers for that long
     */
    public Endpoint check(
        SavedFlow flow,
        Verb verb,
        String result,
        Format format,
        Set<String> asked,
        Map<String, String> inputs,
        Optional<Integer> cacheSeconds,
        boolean isOn
    ) {
        if (flow.version() == 0)
            throw new Conflict("Save this flow first: calls run its last saved version");
        if (cacheSeconds.filter(seconds -> seconds < 1 || seconds > Endpoint.MAX_CACHE_SECONDS).isPresent())
            throw new InvalidFlow(List.of(Problem.ofFlow("an answer can be cached from 1 second to 1 day")));
        var endpoint = new Endpoint(flow.id(), verb, result, format, asked, inputs, cacheSeconds, isOn, Instant.now().truncatedTo(ChronoUnit.MILLIS));
        var problems = isOn ? this.problems(flow, endpoint) : List.<Problem>of();
        if (!problems.isEmpty())
            throw new InvalidFlow(problems);
        return endpoint;
    }

    /** In place of the one that the flow has, if any. As {@link #check} for what it refuses. */
    public Endpoint set(
        SavedFlow flow,
        Verb verb,
        String result,
        Format format,
        Set<String> asked,
        Map<String, String> inputs,
        Optional<Integer> cacheSeconds,
        boolean isOn
    ) {
        var endpoint = this.check(flow, verb, result, format, asked, inputs, cacheSeconds, isOn);
        this.store.set(endpoint);
        if (!isOn)
            this.ready.forget(flow.id());
        return endpoint;
    }

    public void remove(String flow)
    {
        this.store.remove(flow);
        this.forget(flow);
    }

    /** Its connections, which stay open between two calls. The next one opens them again. */
    public void forget(String flow)
    {
        this.ready.forget(flow);
    }

    /** Why no call can be answered, with the flow as it was last saved. What a call leaves out isn't one of them. */
    public List<Problem> problems(SavedFlow flow, Endpoint endpoint)
    {
        if (this.schedules.isAlwaysActive(flow.id()))
            return List.of(Problem.ofFlow("it is always active: disable its schedule first"));
        try {
            var checked = this.flows.read(flow.workspace(), flow.yaml());
            var problems = new ArrayList<>(problems(this.flows, checked));
            if (!problems.isEmpty())
                return problems;
            if (checked.results().isEmpty())
                problems.add(Problem.ofFlow("it has no result to send back: add a flow.collect step"));
            else if (!checked.results().containsKey(endpoint.result()))
                problems.add(Problem.ofFlow("it has no result named " + endpoint.result() + ". It has " + String.join(", ", checked.results().keySet())));
            problems.addAll(problemsOfInputs(checked, endpoint, flow.asIfStarted(ZonedDateTime.now())));
            return problems;
        }
        catch (InvalidFlow e) {
            return e.problems();
        }
    }

    /** What is wrong with a flow that calls run, whatever they are answered with. */
    static List<Problem> problems(Flows flows, Checked flow)
    {
        var problems = flows.problems(flow);
        return problems.isEmpty() ? flow.endless().stream().map(step -> Problem.of(step, "it runs until someone stops it, so a call would never be answered")).toList() : problems;
    }

    private static List<Problem> problemsOfInputs(Checked flow, Endpoint endpoint, RunContext now)
    {
        List<Problem> problems = new ArrayList<>();
        var keys = flow.inputs().stream().map(RunInput::key).collect(Collectors.toSet());
        endpoint.asked().stream().filter(key -> !keys.contains(key)).sorted().forEach(key -> problems.add(Problem.ofFlow("it has no input " + key)));
        /* A call gives those, and is told if it doesn't */
        var awaited = flow.inputs().stream()
            .filter(input -> endpoint.asked().contains(input.key()) && !input.schema().has("default") && endpoint.inputs().getOrDefault(input.key(), "").isBlank())
            .map(RunInput::step)
            .collect(Collectors.toSet())
        ;
        try {
            problems.addAll(flow.forRun(endpoint.inputs(), now).problems());
        }
        catch (InvalidFlow e) {
            e.problems().stream().filter(problem -> problem.step().filter(awaited::contains).isEmpty()).forEach(problems::add);
        }
        return problems;
    }

    /**
     * Runs a flow, and waits for its result. If its endpoint keeps its answers, the same call gets the same one for a while, without a run.
     *
     * @param given the inputs of the call, by key. {@code null} is the same as leaving one out. Those of an address are texts, as someone types them
     * @throws Absent if the flow has no endpoint that is on
     * @throws WrongVerb if it's called with another one
     * @throws InvalidFlow with what is wrong with the inputs
     * @throws Conflict if the flow can't be called as it was last saved
     * @throws FailedCall if there is no answer
     */
    public Answered call(SavedFlow flow, Verb verb, ObjectNode given)
    {
        var endpoint = this.store.find(flow.id()).filter(Endpoint::isOn).orElseThrow(() -> new Absent("This flow has no enabled API"));
        if (endpoint.verb() != verb)
            throw new WrongVerb(endpoint.verb());
        if (this.schedules.isAlwaysActive(flow.id()))
            throw new Conflict("This flow is always active, so it can't be called");
        return endpoint.cacheSeconds().isEmpty()
            ? this.answer(flow, endpoint, given)
            : this.answers.of(new Asked(endpoint, this.flows.stamp(flow), given), () -> this.answer(flow, endpoint, given))
        ;
    }

    private Answered answer(SavedFlow flow, Endpoint endpoint, ObjectNode given)
    {
        if (!this.places.tryAcquire())
            throw new FailedCall(Reason.BUSY, "Too many calls run at once: try again in a moment", Optional.empty());
        var called = this.run(flow, endpoint, given);
        /* What it failed for may be a connection that broke */
        if (called.state() != State.SUCCEEDED)
            this.ready.forget(flow.id());
        return answered(called, endpoint);
    }

    /** It has its place and its connections until its run is over, which can be after its answer: a step may not stop when it's told to. */
    private Called run(SavedFlow flow, Endpoint endpoint, ObjectNode given)
    {
        var over = new CompletableFuture<Void>();
        over.thenRun(this.places::release);
        try {
            var ready = this.ready(flow, endpoint);
            /* It can take time, which the answer doesn't wait for */
            over.thenRunAsync(ready::close, Thread::startVirtualThread);
            var inputs = inputs(ready.flow().inputs(), endpoint, given);
            var id = UUID.randomUUID().toString();
            var now = ZonedDateTime.now();
            var run = ready.flow().forRun(inputs, flow.at(now).started(id, now.toInstant()));
            /* Of a setting that takes an input, for the value that this call gives */
            if (!run.problems().isEmpty())
                throw new InvalidFlow(run.problems());
            return this.scheduler.call(id, flow, run, ready.connections(), inputs, now, this.properties.timeout(), () -> over.complete(null));
        }
        catch (RuntimeException | Error e) {
            over.complete(null);
            throw e;
        }
    }

    private Ready ready(SavedFlow flow, Endpoint endpoint)
    {
        try {
            var ready = this.ready.of(flow);
            if (ready.flow().results().containsKey(endpoint.result()))
                return ready;
            ready.close();
            logger.warn("The flow {} can't be called: it has no result named {}", flow.id(), endpoint.result());
        }
        catch (InvalidFlow e) {
            logger.warn("The flow {} can't be called: {}", flow.id(), e.getMessage());
        }
        throw new Conflict("This flow can't be called as it was last saved: its page shows why");
    }

    /** What the run is given, as someone types it. */
    private static Map<String, String> inputs(List<RunInput> inputs, Endpoint endpoint, ObjectNode given)
    {
        var refused = given.propertyNames().stream().filter(key -> !endpoint.asked().contains(key)).toList();
        if (!refused.isEmpty())
            throw new InvalidFlow(refused.stream().map(key -> Problem.ofFlow("a call has no input " + key + (endpoint.asked().isEmpty() ? "" : ". It takes " + endpoint.asked().stream().sorted().collect(Collectors.joining(", "))))).toList());
        var all = new HashMap<>(endpoint.inputs());
        for (var input : inputs)
            Optional.ofNullable(given.get(input.key())).filter(value -> !value.isNull()).ifPresent(value -> all.put(input.key(), endpoint.verb().isInAddress() ? value.stringValue() : input.written(value)));
        return all;
    }

    private static Answered answered(Called called, Endpoint endpoint)
    {
        var run = Optional.of(called.id());
        if (called.state() == State.LOST)
            throw new FailedCall(Reason.STOPPING, "The server is stopping: try again in a moment", run);
        if (called.isTooLong())
            throw new FailedCall(Reason.TOO_LONG, "The flow took too long, and was stopped", run);
        if (called.state() != State.SUCCEEDED)
            throw new FailedCall(Reason.FAILED, "The flow failed: its run shows why", run);
        var output = called.output().orElseThrow();
        if (!output.has(endpoint.result()))
            return new Answered(called.id(), endpoint.format(), Optional.empty(), Optional.empty());
        Object value = output.get(endpoint.result());
        if (value instanceof AutoCloseable)
            throw new FailedCall(Reason.FAILED, "The result " + endpoint.result() + " is open, and can't be sent: the flow has to read it first", run);
        return new Answered(called.id(), endpoint.format(), Optional.of(textOf(Values.json(value, WHOLE), endpoint.format())), Optional.empty());
    }

    private static String textOf(JsonNode value, Format format)
    {
        return switch (format) {
            case JSON -> Formats.JSON.writeValueAsString(value);
            case TEXT -> value.isString() ? value.stringValue() : Formats.JSON.writeValueAsString(value);
        };
    }

    /**
     * @param run the id of its run
     * @param text empty if the run gave no result, as when a step stopped its value
     * @param age since it was made, if it was for another call
     */
    public record Answered(String run, Format format, Optional<String> text, Optional<Duration> age)
    {
        Answered aged(Duration age)
        {
            return new Answered(this.run, this.format, this.text, Optional.of(age));
        }
    }
}
