package com.noleme.flow.connect.module.internal.build;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Join;
import com.noleme.flow.Pipe;
import com.noleme.flow.Sink;
import com.noleme.flow.Source;
import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.Link;
import com.noleme.flow.connect.module.internal.check.ReadyStep;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.item.Failed;
import com.noleme.flow.connect.module.run.StepPath;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.node.Fallible;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.Slice;
import com.noleme.flow.slice.SliceApplication;
import com.noleme.flow.stream.StreamGenerator;
import com.noleme.flow.stream.StreamJoin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Makes the nodes of a flow. Those of a step are in a slice with its name, which {@link StepPath} reads.
 */
public final class NodeBuilder
{
    private NodeBuilder() {}

    /**
     * @throws InvalidFlow with everything that is wrong, by step
     */
    public static Node[] build(CheckedFlow flow, Resources resources)
    {
        var problems = new ArrayList<>(flow.problems());
        problems.addAll(flow.awaited());
        problems.addAll(resources.missingFor(flow));
        if (!problems.isEmpty())
            throw new InvalidFlow(problems);

        Map<String, Object> nodes = new LinkedHashMap<>();
        flow.steps().forEach((name, step) -> {
            /* The others follow a step that has a problem */
            if (step.needs().stream().allMatch(link -> nodes.containsKey(link.step())))
            {
                try {
                    nodes.put(name, make(name, step, resources, nodes));
                }
                catch (RuntimeException e) {
                    problems.add(Problem.of(name, InvalidFlow.firstLine(e)));
                }
            }
        });
        if (!problems.isEmpty())
            throw new InvalidFlow(problems);
        return nodes.values().stream().flatMap(NodeBuilder::nodes).toArray(Node[]::new);
    }

    /** @param nodes what the steps before it made, by their names */
    private static Object make(String name, ReadyStep step, Resources resources, Map<String, Object> nodes)
    {
        return switch (step) {
            case ReadyStep.OfModule<?, ?> one -> makeStep(name, one, resources, nodes);
            case ReadyStep.OfFlow used -> makeFlow(name, used, resources, nodes);
        };
    }

    private static <R, C extends Record> Object makeStep(String name, ReadyStep.OfModule<R, C> step, Resources resources, Map<String, Object> nodes)
    {
        var type = step.declared().type();
        var inputs = step.links().stream().<Object>map(link -> output(nodes, link)).toList();

        return Slice.<List<Object>, Object>of(name, from -> {
            var watcher = resources.watcher();
            var path = StepPath.of(name);
            var made = type.bind(resources.of(step), step.settings(), from, () -> watcher.paceOf(path));
            step.step().maxParallelism().ifPresent(max -> ((StreamGenerator<?, ?>) made).setMaxParallelism(max));
            step.wrappings().forEach(wrapping -> wrap(made, wrapping.make()));
            Map<String, Object> branches = new LinkedHashMap<>();
            step.step().onError().forEach((branch, takes) -> branches.put(branch, branch((Fallible<?, ?>) made, takes, Optional.ofNullable(step.conditions().get(branch)).map(link -> output(nodes, link))).name(branch)));
            if (step.step().nonFatal().orElse(false))
                absorb(path, (Fallible<?, ?>) made, watcher);

            var outputs = type.outputs().stream().map(output -> MadeNodes.output(made, output.name())).toList();
            nameOutputs(type.outputs(), outputs);
            MadeNodes.nameRest(SliceApplication.current().orElseThrow(), Stream.of(from.stream(), outputs.stream(), Stream.of(made)).flatMap(some -> some).filter(Node.class::isInstance).map(Node.class::cast).toList());
            if (branches.isEmpty())
                return made;
            type.outputs().forEach(output -> branches.put(output.name(), MadeNodes.output(made, output.name())));
            return new Made(branches, List.of(made));
        }).apply(inputs);
    }

    /** Its node is one of those of the step, so its values are counted as those of any output. */
    private static <I, N extends Fallible<I, N>> Pipe<?, Failed> branch(Fallible<I, N> node, FlowDefinition.Branch takes, Optional<FlowOut<Object>> condition)
    {
        return condition.map(other -> node.failures(other, Boolean.TRUE::equals))
            .or(() -> takes.type().map(type -> node.failures(Failed.ofType(type))))
            .or(() -> takes.matching().map(text -> node.failures(Failed.matching(text))))
            .orElseGet(node::failures)
            .pipe(Failed::of)
        ;
    }

    /** An event then tells which output it is about: its name ends with it. */
    private static void nameOutputs(List<Port> outputs, List<Object> nodes)
    {
        for (int i = 0; i < outputs.size(); i++)
        {
            if (nodes.get(i) instanceof FlowOut<?> node && node.getName() == null)
                node.name(outputs.get(i).name());
        }
    }

    /** Its steps are in a slice with its type, in the one with the name of the step. */
    private static Made makeFlow(String name, ReadyStep.OfFlow used, Resources resources, Map<String, Object> nodes)
    {
        Map<String, FlowOut<Object>> inputs = new HashMap<>();
        used.linked().forEach((key, link) -> inputs.put(key, output(nodes, link)));

        return Slice.<Map<String, FlowOut<Object>>, Made>of(name, from -> {
            var made = Slice.<Map<String, FlowOut<Object>>, Map<String, Object>>of(used.type(), linked -> makeSteps(used, linked, resources.within(name))).apply(from);
            Map<String, Object> outputs = new LinkedHashMap<>();
            used.flow().results().forEach((output, result) -> outputs.put(output, CoreModule.passed(output(made, result.value())).name(output)));
            return new Made(outputs, Stream.concat(made.values().stream(), outputs.values().stream()).toList());
        }).apply(inputs);
    }

    private static Map<String, Object> makeSteps(ReadyStep.OfFlow used, Map<String, FlowOut<Object>> linked, Resources resources)
    {
        Map<String, Object> nodes = new LinkedHashMap<>();
        used.flow().steps().forEach((name, step) -> {
            try {
                switch (step) {
                    case ReadyStep.OfModule<?, ?> one when one.settings() instanceof FlowInput input -> nodes.put(name, makeInput(input, used, linked));
                    /* An output of the step instead */
                    case ReadyStep.OfModule<?, ?> one when one.settings() instanceof CoreModule.Collect -> {}
                    case ReadyStep.OfModule<?, ?> one when one.settings() instanceof CoreModule.CollectAll ->
                        nodes.put(name, Slice.<FlowOut<Object>, Object>of(name, items -> items.accumulate().name("value")).apply(output(nodes, one.links().getFirst())));
                    default -> nodes.put(name, make(name, step, resources, nodes));
                }
            }
            catch (RuntimeException e) {
                throw new IllegalArgumentException("in its step " + name + ", " + InvalidFlow.firstLine(e), e);
            }
        });
        return nodes;
    }

    /** What is linked may be out of the limits of the input, which only the run tells. */
    private static FlowOut<Object> makeInput(FlowInput input, ReadyStep.OfFlow used, Map<String, FlowOut<Object>> linked)
    {
        var key = input.key();
        var node = linked.containsKey(key)
            ? linked.get(key).<Object>pipe(value -> {
                var written = input.written(value);
                return input.read(written).orElseThrow(() -> new IllegalArgumentException(key + " " + input.refusal(written)));
            })
            : Flow.<Object>from(() -> used.given().get(key));
        return node.name(key);
    }

    @SuppressWarnings("unchecked")
    private static FlowOut<Object> output(Map<String, Object> nodes, Link link)
    {
        var made = nodes.get(link.step());
        var output = link.output().name();
        return (FlowOut<Object>) (made instanceof Made(var outputs, _) ? outputs.get(output) : MadeNodes.output(made, output));
    }

    private static Stream<Node> nodes(Object made)
    {
        return switch (made) {
            case Node node -> Stream.of(node);
            case Made(_, var nodes) -> nodes.stream().flatMap(NodeBuilder::nodes);
            /* The nodes of a slice that has several outputs are found from what it follows */
            default -> Stream.empty();
        };
    }

    private static void wrap(Object node, Wrapper wrapper)
    {
        switch (node) {
            case Source<?> source -> source.with(wrapper);
            case Pipe<?, ?> pipe -> pipe.with(wrapper);
            case Join<?, ?, ?> join -> join.with(wrapper);
            case StreamJoin<?, ?, ?> join -> join.with(wrapper);
            case Sink<?> sink -> sink.with(wrapper);
            default -> throw new IllegalStateException("with is for a step that makes one node, which can fail");
        }
    }

    private static <I, N extends Fallible<I, N>> void absorb(String step, Fallible<I, N> node, Watcher watcher)
    {
        node.nonFatal(letter -> watcher.failed(step, letter));
    }

    /**
     * What a flow makes when it is a step.
     *
     * @param nodes of its steps: a run has to know of those that lead to no output
     */
    private record Made(Map<String, Object> outputs, List<Object> nodes) {}
}
