package com.noleme.flow.connect.module.internal.build;

import com.noleme.flow.FlowOut;
import com.noleme.flow.Join;
import com.noleme.flow.Pipe;
import com.noleme.flow.Sink;
import com.noleme.flow.Source;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import com.noleme.flow.node.SimpleNode;
import com.noleme.flow.slice.SliceApplication;
import com.noleme.flow.stream.StreamAccumulator;
import com.noleme.flow.stream.StreamGenerator;
import com.noleme.flow.stream.StreamJoin;
import com.noleme.flow.stream.WindowAccumulator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Finds its way among the nodes that a type of step made: one, or those of a slice.
 */
public final class MadeNodes
{
    private MadeNodes() {}

    /**
     * The node of an output.
     *
     * @param made a node, or a record of several
     */
    public static Object output(Object made, String port)
    {
        if (made instanceof Node)
            return made;
        try {
            var accessor = made.getClass().getDeclaredMethod(port);
            accessor.setAccessible(true);
            return accessor.invoke(made);
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Names the nodes of a slice that have no name nor an actor whose class tells, by their kind: metrics leave out a node
     * without a name, and who writes a file can't name those.
     *
     * @param some nodes of the slice, or next to it
     */
    static void nameRest(SliceApplication slice, List<Node> some)
    {
        Map<Kind, Integer> named = new HashMap<>();
        for (Node node : inOrder(some, made -> isIn(made, slice)))
        {
            if (label(node).isPresent())
                continue;
            int rank = named.merge(kind(node), 1, Integer::sum);
            var name = kind(node) + (rank == 1 ? "" : " " + rank);
            switch (node) {
                case FlowOut<?> out -> out.name(name);
                case Sink<?> sink -> sink.name(name);
                default -> throw new IllegalStateException(node + " can't be named");
            }
        }
    }

    private static boolean isIn(Node node, SliceApplication slice)
    {
        return Stream.iterate(node.getOrigin(), Optional::isPresent, in -> in.get().enclosing()).anyMatch(in -> in.get() == slice);
    }

    /** All the nodes that can be reached from these through those that are wanted, each after those it follows. */
    public static List<Node> inOrder(List<Node> some, Predicate<Node> isWanted)
    {
        Map<Node, Boolean> found = new LinkedHashMap<>();
        var left = new ArrayDeque<>(some);
        while (!left.isEmpty())
        {
            var node = left.poll();
            if (found.put(node, true) == null)
                Stream.of(node.getUpstream(), node.getRequirements(), node.getDownstream(), node.getRequiredBy(), node.getRelated()).flatMap(List::stream).filter(isWanted).forEach(left::add);
        }
        found.keySet().removeIf(isWanted.negate());
        List<Node> ordered = new ArrayList<>();
        var waiting = new ArrayList<>(found.keySet());
        while (!waiting.isEmpty())
        {
            var next = waiting.stream().filter(node -> before(node).noneMatch(waiting::contains)).findFirst().orElseThrow();
            ordered.add(next);
            waiting.remove(next);
        }
        return ordered;
    }

    public static Stream<Node> before(Node node)
    {
        return Stream.concat(node.getUpstream().stream(), node.getRequirements().stream()).distinct();
    }

    public static Kind kind(Node node)
    {
        return switch (node) {
            /* shortcut: a node that opens a resource is a "from" or a "pipe", until noleme-flow tells which ones do */
            case Source<?> _ -> Kind.FROM;
            case Pipe<?, ?> _ -> node.getUpstream().containsAll(node.getRequirements()) ? Kind.PIPE : Kind.WAIT_FOR;
            case Join<?, ?, ?> _, StreamJoin<?, ?, ?> _ -> Kind.JOIN;
            case StreamGenerator<?, ?> _ -> Kind.STREAM;
            case StreamAccumulator<?, ?> _, WindowAccumulator<?, ?> _ -> Kind.ACCUMULATE;
            case Recipient<?> _ -> Kind.COLLECT;
            case Sink<?> _ -> Kind.SINK;
            default -> throw new IllegalStateException("noleme-flow has no such node: " + node);
        };
    }

    /** Its name, or else the class of its actor. A lambda has none. */
    public static Optional<String> label(Node node)
    {
        if (node.getName() != null)
            return Optional.of(node.getName());
        var actor = switch (node) {
            case SimpleNode<?> simple -> simple.getActor();
            case Join<?, ?, ?> join -> join.getActor();
            case StreamJoin<?, ?, ?> join -> join.getActor();
            default -> node;
        };
        return Optional.of(actor.getClass()).filter(type -> !type.isHidden() && !type.isAnonymousClass() && !type.getName().startsWith("com.noleme.flow.internal.")).map(Class::getSimpleName);
    }
}
