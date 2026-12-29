package com.noleme.flow.connect.module.internal.describe;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.module.description.Inside;
import com.noleme.flow.connect.module.description.Inside.Inner;
import com.noleme.flow.connect.module.internal.build.MadeNodes;
import com.noleme.flow.connect.module.internal.build.Resources;
import com.noleme.flow.connect.module.internal.check.Catalogue;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.Link;
import com.noleme.flow.connect.module.internal.check.ReadyStep;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.SliceApplication;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Tells what a step is made of.
 */
public final class Insides
{
    private Insides() {}

    /** The nodes that its type makes. Nothing runs. */
    public static <R, C extends Record> Inside of(ReadyStep.OfModule<R, C> step, Resources resources)
    {
        var type = step.declared().type();
        Map<String, Node> inputs = new LinkedHashMap<>();
        type.inputs().forEach(input -> inputs.put(input.name(), Flow.from(() -> null)));
        var made = type.bind(resources.of(step), step.settings(), List.copyOf(inputs.values()), () -> Pace.GO_ON);

        Map<String, Node> outputs = new LinkedHashMap<>();
        type.outputs().forEach(output -> outputs.put(output.name(), (Node) MadeNodes.output(made, output.name())));
        return of(inputs, outputs);
    }

    /**
     * The steps of a flow, rather than all their nodes. One whose settings wait for a value is there too.
     *
     * @param flow as it is, whatever a step that uses it changes in it
     * @param taken the settings of each step that name an input of it, once they are changed
     */
    public static Inside of(CheckedFlow flow, Map<String, Set<CheckedFlow.Taken>> taken, Catalogue catalogue)
    {
        Map<String, String> inputs = new LinkedHashMap<>();
        flow.inputs().keySet().forEach(key -> inputs.put(key, "in" + inputs.size()));
        Map<String, String> ids = new HashMap<>();
        Map<String, Kind> kinds = new LinkedHashMap<>();
        flow.definition().steps().forEach((name, step) -> {
            var type = catalogue.declared(step).map(Catalogue.Declared::type);
            if (flow.steps().get(name) instanceof ReadyStep.OfModule<?, ?> one && one.settings() instanceof FlowInput input)
                ids.put(name, inputs.get(input.key()));
            else if (type.isPresent() ? type.get().settings() != CoreModule.Collect.class : flow.flows().containsKey(name))
            {
                ids.put(name, "n" + kinds.size());
                kinds.put(name, type.map(NodeType::kind).orElse(Kind.SLICE));
            }
        });

        List<Inner> nodes = new ArrayList<>();
        kinds.forEach((name, kind) -> {
            var step = flow.definition().steps().get(name);
            var from = step.in().stream().map(Link::stepOf).map(ids::get).filter(Objects::nonNull).distinct().toList();
            nodes.add(new Inner(ids.get(name), kind, Optional.of(name), Optional.of(step.type()), List.of(), from, taken.get(name).stream().map(one -> inputs.get(one.key())).distinct().toList(), Optional.of(step)));
        });
        Map<String, String> outputs = new LinkedHashMap<>();
        flow.results().forEach((name, result) -> outputs.put(name, ids.get(result.value().step())));
        return new Inside(inputs, List.copyOf(nodes), outputs);
    }

    /**
     * @param inputs the nodes put before it, by the name of its inputs
     * @param outputs the nodes that give its outputs, by their names
     */
    private static Inside of(Map<String, Node> inputs, Map<String, Node> outputs)
    {
        Map<Node, String> ids = new LinkedHashMap<>();
        inputs.values().forEach(node -> ids.put(node, "in" + ids.size()));

        List<Inner> nodes = new ArrayList<>();
        for (Node node : MadeNodes.inOrder(Stream.concat(inputs.values().stream(), outputs.values().stream()).toList(), _ -> true))
        {
            if (ids.containsKey(node))
                continue;
            ids.put(node, "n" + nodes.size());
            nodes.add(new Inner(ids.get(node), MadeNodes.kind(node), MadeNodes.label(node), node.getLocation(), slices(node), MadeNodes.before(node).map(ids::get).toList(), List.of(), Optional.empty()));
        }
        return new Inside(named(inputs, ids), List.copyOf(nodes), named(outputs, ids));
    }

    private static Map<String, String> named(Map<String, Node> ports, Map<Node, String> ids)
    {
        Map<String, String> named = new LinkedHashMap<>();
        ports.forEach((name, node) -> named.put(name, ids.get(node)));
        return named;
    }

    private static List<String> slices(Node node)
    {
        List<String> slices = new ArrayList<>();
        for (Optional<SliceApplication> slice = node.getOrigin(); slice.isPresent(); slice = slice.get().enclosing())
            slices.addFirst(slice.get().slice().orElse("a slice"));
        return slices.isEmpty() ? List.of() : List.copyOf(slices.subList(1, slices.size()));
    }
}
