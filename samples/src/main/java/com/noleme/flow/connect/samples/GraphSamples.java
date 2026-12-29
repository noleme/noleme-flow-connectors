package com.noleme.flow.connect.samples;

import com.noleme.flow.Concurrency;
import com.noleme.flow.DeadLetter;
import com.noleme.flow.Flow;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.FlowDefinition.Connection;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.io.output.Output;

import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class GraphSamples
{
    private GraphSamples() {}

    private static final FlowTypes TYPES = new FlowTypes(FlowModule.all()); // those of the libraries that are there

    /**
     * Tells what is wrong in a file, by step and by setting. Nothing runs, and nothing is connected to.
     */
    static List<Problem> check(Path file)
    {
        return TYPES.check(FlowDefinition.read(file)).problems();
    }

    /**
     * Runs the flow that a file describes.
     */
    static Output run(Path file, Map<String, String> inputs, SecretResolver secrets) throws Exception
    {
        var flow = TYPES.check(FlowDefinition.read(file)).forRun(inputs);

        try (var connections = flow.connect(secrets)) {
            return Flow.createParallel(Concurrency.of(4), flow.build(connections.and())).run(flow.input());
        }
    }

    /**
     * Makes a flow ready for a run whose settings can tell which one it is, and when.
     */
    static Checked named(Path file, Map<String, String> inputs) throws Exception
    {
        var run = new RunContext(Optional.empty(), Optional.of("orders-of-the-day"), Optional.empty(), ZonedDateTime.now());
        return TYPES.check(FlowDefinition.read(file)).forRun(inputs, run);
    }

    /**
     * Runs one flow of several, which can have the others as steps.
     */
    static Output runOne(String name, Map<String, FlowDefinition> flows, Map<String, Connection> shared, SecretResolver secrets) throws Exception
    {
        var all = new HashMap<String, FlowDefinition>();
        flows.forEach((other, flow) -> all.put(other, flow.within(shared))); // each hides those of the same name with its own

        var flow = TYPES.with(all).check(all.get(name)).forRun(Map.of());
        try (var connections = flow.connect(secrets)) {
            return Flow.createPipeline(flow.build(connections.and())).run(flow.input());
        }
    }

    /**
     * Follows a run, and can end its streams.
     */
    record Followed(Consumer<String> log, AtomicBoolean isOver) implements Watcher
    {
        @Override
        public void failed(String step, DeadLetter<?> letter)
        {
            this.log.accept(step + " left out " + letter.value() + ": " + letter.cause().getMessage());
        }

        /* What a flow.sample was given */
        @Override
        public void saw(String step, String name, int last, Object value)
        {
            this.log.accept(name + ": " + value);
        }

        @Override
        public Pace paceOf(String step)
        {
            return this.isOver.get() ? Pace.STOP : Pace.GO_ON;
        }
    }

    static Output follow(Path file, Watcher watcher, SecretResolver secrets) throws Exception
    {
        var flow = TYPES.check(FlowDefinition.read(file)).forRun(Map.of());

        try (var connections = flow.connect(secrets)) {
            return Flow.createPipeline(flow.build(connections.and(FlowTypes.FLOW.with(watcher)))).run(flow.input());
        }
    }
}
