package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.module.internal.code.Given.Output;
import com.noleme.flow.connect.module.internal.code.JavaTypes.Written;
import com.noleme.flow.connect.module.internal.code.JavaValues.Argument;
import com.noleme.flow.connect.module.internal.step.StepClass;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Writes the call that makes the nodes of a step, for one that is a class. What javac finds of its types is found here too, since noleme-flow
 * wants the exact ones.
 */
final class Calls
{
    private final JavaTypes types;

    Calls(JavaTypes types)
    {
        this.types = types;
    }

    /** @param made what makes the step */
    Given of(StepClass step, String made, List<Source> from)
    {
        Map<TypeVariable<?>, Written> variables = new HashMap<>();
        var chain = switch (step.kind()) {
            case FROM -> Chain.of(this.types.name(Flow.class) + ".from(" + made + ")");
            case PIPE -> this.taken(from.getFirst(), step.in().getFirst(), variables).then(".pipe(" + made + ")");
            case OPEN -> from.isEmpty()
                ? Chain.of(this.types.name(Flow.class) + ".open(" + made + ")")
                : this.taken(from.getFirst(), step.in().getFirst(), variables).then(".open(" + made + ")");
            case STREAM -> this.taken(from.getFirst(), step.in().getFirst(), variables).then(".stream(" + made + ")");
            case ACCUMULATE -> this.taken(from.getFirst(), step.in().getFirst(), variables).then(".accumulate(" + made + ")");
            case SINK -> this.taken(from.getFirst(), step.in().getFirst(), variables).then(".sink(" + made + ")");
            case JOIN -> this.taken(from.getFirst(), step.in().getFirst(), variables)
                .then(".join(" + this.taken(from.getLast(), step.in().getLast(), variables).write() + ", " + made + ")");
            case SLICE -> this.slice(step, made, from, variables);
            case INPUT, WAIT_FOR, OR, COLLECT, SAMPLE -> throw new IllegalStateException(step.kind() + " isn't the kind of a class");
        };
        if (step.out().isEmpty())
            return new Given(chain, new LinkedHashMap<>());

        var out = step.out().getFirst();
        if (!StepClass.isRecordOfNodes(StepClass.raw(out)))
            return Given.value(chain, this.types.of(out, variables));
        var outputs = new LinkedHashMap<String, Output>();
        var ofRecord = this.ofRecord(out, variables);
        for (var node : StepClass.raw(out).getRecordComponents())
            outputs.put(node.getName(), new Output(this.types.of(StepClass.ofNodes(node.getGenericType()), ofRecord), "." + node.getName() + "()"));
        return new Given(chain, outputs);
    }

    /** A record has type variables of its own, which a step gives its own to. */
    private Map<TypeVariable<?>, Written> ofRecord(Type nodes, Map<TypeVariable<?>, Written> variables)
    {
        if (!(nodes instanceof ParameterizedType generic))
            return Map.of();
        var own = StepClass.raw(generic).getTypeParameters();
        return IntStream.range(0, own.length).boxed().collect(Collectors.toMap(i -> own[i], i -> this.types.of(generic.getActualTypeArguments()[i], variables)));
    }

    private Chain slice(StepClass step, String made, List<Source> from, Map<TypeVariable<?>, Written> variables)
    {
        if (from.isEmpty())
            return Chain.of(this.types.name(Flow.class) + ".from(" + made + ")");
        var in = StepClass.raw(step.in().getFirst());
        if (!StepClass.isRecordOfNodes(in))
            return this.taken(from.getFirst(), step.in().getFirst(), variables).then(".pipe(" + made + ")");
        var nodes = in.getRecordComponents();
        var all = IntStream.range(0, nodes.length)
            .mapToObj(i -> new Argument(nodes[i].getName(), this.taken(from.get(i), StepClass.ofNodes(nodes[i].getGenericType()), variables).write()))
            .toList();
        return Chain.of(made).then(".apply(" + JavaValues.make(this.types, in, all) + ")");
    }

    /**
     * A node whose values have the type that a step takes. noleme-flow wants the exact one, and a flow may know less of a value, or more.
     *
     * @param variables is given what the type variables of the step turn out to be
     */
    private Chain taken(Source source, Type wanted, Map<TypeVariable<?>, Written> variables)
    {
        /* As for a node of anything, in a record of nodes */
        if (wanted instanceof WildcardType any && StepClass.raw(any).isAssignableFrom(source.type().raw()))
            return source.chain();
        find(wanted, source.type(), variables);
        var type = this.types.of(wanted, variables);
        if (wanted instanceof TypeVariable<?> any)
            variables.putIfAbsent(any, type);
        return this.cast(source, type);
    }

    /**
     * What javac finds of the type variables of a step, from what it is given.
     * <p>
     * shortcut: a class with fewer or more type variables than the one that it is taken as, as with a table that is an {@code Iterable<Row>},
     * tells nothing. To do when a step gives such a value to {@code flow.each}.
     */
    private static void find(Type wanted, Written given, Map<TypeVariable<?>, Written> variables)
    {
        if (!StepClass.raw(wanted).isAssignableFrom(given.raw()) || given.text().startsWith("?"))
            return;
        switch (wanted) {
            case TypeVariable<?> any when !variables.containsKey(any) -> {
                variables.put(any, given);
                find(any.getBounds()[0], given, variables);
            }
            case ParameterizedType generic when generic.getActualTypeArguments().length == given.of().size() ->
                IntStream.range(0, given.of().size()).forEach(i -> find(generic.getActualTypeArguments()[i], given.of().get(i), variables));
            default -> {}
        }
    }

    /** A node of another type of values, which they are known to have. */
    Chain cast(Source source, Written type)
    {
        if (source.type().text().equals(type.text()))
            return source.chain();
        /* Java refuses to turn a list of something into a list of something else, unless it forgets what it was in between */
        boolean isSure = source.type().raw() == Object.class || type.raw().getTypeParameters().length == 0;
        var forgotten = isSure ? "" : "(" + this.types.name(type.raw()) + Arrays.stream(type.raw().getTypeParameters()).map(_ -> "?").collect(Collectors.joining(", ", "<", ">")) + ") ";
        return source.chain().then(".pipe(value -> (" + type.text() + ") " + forgotten + "value)" + (source.isNonFatal() ? ".nonFatal()" : ""));
    }
}
