package com.noleme.flow.connect.module.type;

import com.noleme.flow.Endable;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.internal.Held;
import com.noleme.flow.connect.module.internal.step.Arguments;
import com.noleme.flow.connect.module.internal.step.StepClass;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.slice.Slice;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * A type of step: how to make a node, or the nodes of a slice, from a resource and settings.
 * <p>
 * {@link #of} reads it all from the class of the step. The constructors are for what noleme-flow does itself, which isn't a class.
 * <p>
 * What goes in and out is told by classes, so that a wrong link is told before a run. They can't tell what a collection holds.
 *
 * @param description what it does, in one paragraph of Markdown, for who picks it in a UI
 * @param settings what a file gives it: only data
 * @param step the class that it is, if {@link #of} made it
 * @param <R> what its module needs
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public record NodeType<R, C extends Record>(
    String name,
    String description,
    Kind kind,
    List<Port> inputs,
    List<Port> outputs,
    Class<C> settings,
    Binding<R, C> binding,
    Optional<StepClass> step
) {
    public NodeType(String name, String description, Kind kind, List<Port> inputs, List<Port> outputs, Class<C> settings, Binding<R, C> binding)
    {
        this(name, description, kind, inputs, outputs, settings, binding, Optional.empty());
    }

    /** Whether a run can hold back the stream that it starts. */
    public boolean hasPace()
    {
        return this.binding instanceof Paced<?, ?>;
    }

    /** Whether it starts a stream that only ends with its run. */
    public boolean isEndless()
    {
        return this.binding instanceof StreamingSlice<?, ?, ?> slice && slice.isEndless();
    }

    /**
     * @param inputs the nodes that it follows
     * @param pace asked before each item of the stream that it starts, if it {@link #hasPace}
     * @return a node, or a record of several
     */
    public Object bind(R resource, C settings, List<Object> inputs, Supplier<Pace> pace)
    {
        return this.binding instanceof Paced<R, C> paced ? paced.bind(resource, settings, inputs, pace) : this.binding.bind(resource, settings, inputs);
    }

    /**
     * A step that is a public class: an actor, such as a {@code Transformer}, or a {@link Slice}. What its constructor takes is its settings,
     * apart from what the module needs, which the run gives. A record tells their names. A slice has to be compiled with {@code -parameters},
     * and one with several public constructors has {@code @JsonCreator} on the one for this.
     * <p>
     * It is also made without what the module needs, to check its settings: its constructor can't refuse that.
     *
     * @param inputs the names of the two inputs of a {@code BiTransformer}. The others need none
     * @throws IllegalArgumentException if the class can't be a step
     */
    public static <R> NodeType<R, ?> of(String name, String description, Class<?> step, String... inputs)
    {
        var read = StepClass.of(step);
        if (inputs.length != (read.kind() == Kind.JOIN ? 2 : 0))
            throw new IllegalArgumentException(name + (read.kind() == Kind.JOIN ? " joins two values: give the names of its inputs" : " joins nothing: its input needs no name"));
        var in = read.kind() == Kind.JOIN
            ? List.of(new Port(inputs[0], StepClass.raw(read.in().getFirst())), new Port(inputs[1], StepClass.raw(read.in().getLast())))
            : read.in().stream().flatMap(type -> ports(StepClass.raw(type)).stream()).toList()
        ;
        var out = read.out().stream().flatMap(type -> ports(StepClass.raw(type)).stream()).toList();
        return new NodeType<R, Arguments>(name, description, read.kind(), in, out, Arguments.class, binding(read), Optional.of(read));
    }

    /**
     * Same as {@link #of}, for a slice that starts a stream: a run can then hold it back, or end it.
     *
     * @param through gives the same slice, whose stream goes through what it is given
     */
    public static <R, O, S extends Slice<?, ?>> NodeType<R, ?> ofStream(String name, String description, Class<S> step, BiFunction<S, UnaryOperator<Generator<O>>, S> through)
    {
        return stream(name, description, step, through, false);
    }

    /**
     * Same as {@link #ofStream}, for a stream that goes on until its run is stopped, such as the messages to come. When the run has to end,
     * it stops there. One that has to give what it took first is {@link Endable}.
     */
    public static <R, O, S extends Slice<?, ?>> NodeType<R, ?> ofEndlessStream(String name, String description, Class<S> step, BiFunction<S, UnaryOperator<Generator<O>>, S> through)
    {
        return stream(name, description, step, through, true);
    }

    private static <R, O, S extends Slice<?, ?>> NodeType<R, ?> stream(String name, String description, Class<S> step, BiFunction<S, UnaryOperator<Generator<O>>, S> through, boolean isEndless)
    {
        var type = NodeType.<R>of(name, description, step);
        return new NodeType<R, Arguments>(name, description, type.kind(), type.inputs(), type.outputs(), Arguments.class, new StreamingSlice<>(type.step().orElseThrow(), through, isEndless), type.step());
    }

    private static Object applied(Slice slice, StepClass step, List<Object> inputs)
    {
        return slice.apply(gather(StepClass.raw(step.in().getFirst()), inputs));
    }

    private static <R> Binding<R, Arguments> binding(StepClass step)
    {
        return switch (step.kind()) {
            case FROM -> (r, c, _) -> Flow.from((Extractor) step.made().make(r, c));
            case PIPE -> (r, c, from) -> node(from, 0).pipe((Transformer) step.made().make(r, c));
            case OPEN -> (r, c, from) -> from.isEmpty() ? Flow.open((Extractor) step.made().make(r, c)) : node(from, 0).open((Transformer) step.made().make(r, c));
            case STREAM -> new Streaming<>((r, c) -> (Transformer<Object, Generator<Object>>) step.made().make(r, c));
            case JOIN -> (r, c, from) -> node(from, 0).join(node(from, 1), (BiTransformer) step.made().make(r, c));
            case ACCUMULATE -> (r, c, from) -> node(from, 0).accumulate((Accumulator) step.made().make(r, c));
            case SINK -> (r, c, from) -> node(from, 0).sink((Loader) step.made().make(r, c));
            case SLICE -> (r, c, from) -> applied((Slice) step.made().make(r, c), step, from);
            case INPUT, WAIT_FOR, OR, COLLECT, SAMPLE -> throw new IllegalStateException(step.kind() + " isn't the kind of a class");
        };
    }

    private static FlowOut<Object> node(List<Object> inputs, int index)
    {
        return (FlowOut<Object>) inputs.get(index);
    }

    private static List<Port> value(Class<?> type)
    {
        return List.of(new Port("value", type));
    }

    private static List<Port> ports(Class<?> type)
    {
        if (type == Void.class)
            return List.of();
        return StepClass.isRecordOfNodes(type)
            ? Arrays.stream(type.getRecordComponents()).map(node -> new Port(node.getName(), valueOf(node.getGenericType()))).toList()
            : value(type)
        ;
    }

    /** {@code InputStream} for a {@code FlowOut<InputStream>}. */
    private static Class<?> valueOf(Type node)
    {
        return node instanceof ParameterizedType type ? StepClass.raw(type.getActualTypeArguments()[0]) : Object.class;
    }

    private static Object gather(Class<?> type, List<Object> inputs)
    {
        if (!StepClass.isRecordOfNodes(type))
            return inputs.isEmpty() ? null : inputs.getFirst();
        try {
            var constructor = type.getDeclaredConstructor(Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType).toArray(Class[]::new));
            constructor.setAccessible(true);
            return constructor.newInstance(inputs.toArray());
        }
        catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Port(String name, Class<?> type)
    {
        /** An {@code Object} may be anything: only the run tells. */
        public boolean accepts(Port from)
        {
            return this.type.isAssignableFrom(from.type()) || from.type() == Object.class;
        }
    }

    /** Creates its nodes, bound to those it is given. */
    @FunctionalInterface
    public interface Binding<R, C>
    {
        Object bind(R resource, C settings, List<Object> inputs);
    }

    /** Starts a stream that a run can hold back. */
    private sealed interface Paced<R, C> extends Binding<R, C>
    {
        Object bind(R resource, C settings, List<Object> inputs, Supplier<Pace> pace);

        @Override
        default Object bind(R resource, C settings, List<Object> inputs)
        {
            return this.bind(resource, settings, inputs, () -> Pace.GO_ON);
        }
    }

    private record Streaming<R, C>(BiFunction<R, C, Transformer<Object, Generator<Object>>> actor) implements Paced<R, C>
    {
        @Override
        public Object bind(R resource, C settings, List<Object> inputs, Supplier<Pace> pace)
        {
            var streams = this.actor.apply(resource, settings);
            return node(inputs, 0).stream(value -> Held.of(streams.transform(value), false, pace));
        }
    }

    private record StreamingSlice<R, O, S extends Slice<?, ?>>(StepClass step, BiFunction<S, UnaryOperator<Generator<O>>, S> through, boolean isEndless) implements Paced<R, Arguments>
    {
        @Override
        public Object bind(R resource, Arguments settings, List<Object> inputs, Supplier<Pace> pace)
        {
            var slice = this.through.apply((S) this.step.made().make(resource, settings), items -> Held.of(items, this.isEndless, pace));
            return applied(slice, this.step, inputs);
        }
    }
}
