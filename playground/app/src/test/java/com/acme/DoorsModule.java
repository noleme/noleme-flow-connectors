package com.acme;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.slice.Slice;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/** Stands for the module of a library that the application doesn't know, whose connections can't always be closed. */
public record DoorsModule() implements FlowModule<DoorsModule.Door>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of("com.acme", "doors");
    }

    @Override
    public String description()
    {
        return "Of a test";
    }

    @Override
    public Class<Door> needs()
    {
        return Door.class;
    }

    @Override
    public List<NodeType<Door, ?>> types()
    {
        return List.of(
            NodeType.of("knock", "Tells who is there", Knock.class),
            NodeType.of("push", "Takes its time, and can't be stopped", Push.class),
            NodeType.ofEndlessStream("rings", "Rings twenty times a second, until someone comes", Rings.class, Rings::through),
            NodeType.of("maze", "Gives a list in a list, and so on, deeper than JSON can be written", Maze.class)
        );
    }

    @Override
    public Optional<ConnectionType<Door, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("A door", Door.class, (door, _) -> door));
    }

    public record Knock(Door door) implements Extractor<String>
    {
        @Override
        public String extract()
        {
            return "nobody";
        }
    }

    public record Maze() implements Extractor<Object>
    {
        @Override
        public Object extract()
        {
            return Stream.iterate((Object) List.of(), List::of).skip(600).findFirst().orElseThrow();
        }
    }

    /** Like a long computation, which doesn't look at its interruption. */
    public record Push(int seconds) implements Extractor<String>
    {
        @Override
        public String extract()
        {
            long end = System.nanoTime() + Duration.ofSeconds(this.seconds).toNanos();
            for (long left = end - System.nanoTime(); left > 0; left = end - System.nanoTime())
            {
                try {
                    Thread.sleep(Duration.ofNanos(left));
                }
                catch (InterruptedException _) {
                    /* It goes on */
                }
            }
            return "open";
        }
    }

    /** Numbers from 1. */
    public static final class Rings extends Slice<Void, FlowOut<Integer>>
    {
        private final UnaryOperator<Generator<Integer>> through;

        public Rings()
        {
            this(rings -> rings);
        }

        private Rings(UnaryOperator<Generator<Integer>> through)
        {
            super("rings");
            this.through = through;
        }

        Rings through(UnaryOperator<Generator<Integer>> other)
        {
            return new Rings(other);
        }

        @Override
        protected FlowOut<Integer> define(Void none)
        {
            return Flow.stream(() -> {
                var rang = new AtomicInteger();
                return this.through.apply(() -> {
                    Thread.sleep(50);
                    return Next.item(rang.incrementAndGet());
                });
            });
        }
    }

    record Door(boolean sticks) implements AutoCloseable
    {
        @Override
        public void close()
        {
            if (this.sticks)
                throw new IllegalStateException("it sticks");
        }
    }
}
