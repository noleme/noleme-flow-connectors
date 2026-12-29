package com.noleme.flow.connect.module.internal.step;

import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.Slice;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.List;

/**
 * A step that is a public class, an actor or a slice. What it is comes from what it implements.
 *
 * @param in the type of each value that goes in. For a slice, it can also be a record of nodes, or {@code Void}
 * @param out the same, for what goes out
 */
public record StepClass(MadeClass made, Kind kind, List<Type> in, List<Type> out)
{
    private static final List<Class<?>> ACTORS = List.of(Extractor.class, Transformer.class, BiTransformer.class, Accumulator.class, Loader.class);

    /**
     * @throws IllegalArgumentException if it can't be one, with what to do about it
     */
    public static StepClass of(Class<?> step)
    {
        var made = MadeClass.of(step);
        if (Slice.class.isAssignableFrom(step))
        {
            if (!(step.getGenericSuperclass() instanceof ParameterizedType slice) || slice.getRawType() != Slice.class)
                throw MadeClass.refused(step, "doesn't extend Slice itself, which tells what goes in and out");
            var nodes = slice.getActualTypeArguments();
            return new StepClass(made, Kind.SLICE, List.of(ofNodes(nodes[0])), List.of(ofNodes(nodes[1])));
        }
        return ofActor(step, made);
    }

    /** One whose output has to be closed opens it, and one that gives a generator starts a stream. */
    private static StepClass ofActor(Class<?> step, MadeClass made)
    {
        var actor = Arrays.stream(step.getGenericInterfaces())
            .filter(ParameterizedType.class::isInstance)
            .map(ParameterizedType.class::cast)
            .filter(one -> ACTORS.contains(raw(one)))
            .findFirst()
            .orElseThrow(() -> MadeClass.refused(step, "is neither a slice nor an actor: it has to implement one itself, such as Transformer"))
        ;
        var types = List.of(actor.getActualTypeArguments());
        if (raw(actor) == Extractor.class)
            return new StepClass(made, isClosed(types.getFirst()) ? Kind.OPEN : Kind.FROM, List.of(), types);
        if (raw(actor) == Loader.class)
            return new StepClass(made, Kind.SINK, types, List.of());
        if (raw(actor) == BiTransformer.class)
            return new StepClass(made, Kind.JOIN, types.subList(0, 2), types.subList(2, 3));
        if (raw(actor) == Accumulator.class)
            return new StepClass(made, Kind.ACCUMULATE, types.subList(0, 1), types.subList(1, 2));
        if (types.get(1) instanceof ParameterizedType stream && raw(stream) == Generator.class)
            return new StepClass(made, Kind.STREAM, types.subList(0, 1), List.of(stream.getActualTypeArguments()[0]));
        return new StepClass(made, isClosed(types.get(1)) ? Kind.OPEN : Kind.PIPE, types.subList(0, 1), types.subList(1, 2));
    }

    private static boolean isClosed(Type given)
    {
        return AutoCloseable.class.isAssignableFrom(raw(given));
    }

    /** {@code InputStream} for a {@code FlowOut<InputStream>}, and a record of nodes for itself. */
    public static Type ofNodes(Type type)
    {
        return Node.class.isAssignableFrom(raw(type)) && type instanceof ParameterizedType node ? node.getActualTypeArguments()[0] : type;
    }

    /** What a slice takes or gives when it is several nodes. */
    public static boolean isRecordOfNodes(Class<?> type)
    {
        return type.isRecord() && type.getRecordComponents().length > 0
            && Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType).allMatch(Node.class::isAssignableFrom)
        ;
    }

    /** What is known of it without what only a flow tells: {@code Object} for a {@code T}. */
    public static Class<?> raw(Type type)
    {
        return switch (type) {
            case Class<?> known -> known;
            case ParameterizedType generic -> raw(generic.getRawType());
            case WildcardType wildcard -> raw(wildcard.getUpperBounds()[0]);
            case TypeVariable<?> any -> raw(any.getBounds()[0]);
            default -> Object.class;
        };
    }
}
