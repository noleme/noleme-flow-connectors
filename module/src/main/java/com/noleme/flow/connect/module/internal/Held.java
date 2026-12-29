package com.noleme.flow.connect.module.internal;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import com.noleme.flow.connect.module.run.Pace;

import java.util.function.Supplier;

/** A stream that goes at the pace that someone wants. */
public record Held<O>(Generator<O> stream, Supplier<Pace> pace) implements Generator<O>, AutoCloseable
{
    public static <O> Generator<O> of(Generator<O> stream, Supplier<Pace> pace)
    {
        var held = new Held<>(stream, pace);
        return stream instanceof Rewindable start ? new FromTheStart<>(held, start) : held;
    }

    @Override
    public Next<O> next() throws Exception
    {
        return switch (this.pace.get()) {
            case GO_ON -> this.stream.next();
            case WAIT -> {
                Thread.sleep(HeldProperties.DEFAULT.betweenLooks());
                yield Next.skip();
            }
            case STOP -> Next.stop();
        };
    }

    @Override
    public void close() throws Exception
    {
        if (this.stream instanceof AutoCloseable closeable)
            closeable.close();
    }

    /** The runtime takes a stream for one that can start over by its type. */
    private record FromTheStart<O>(Held<O> held, Rewindable start) implements Generator<O>, Rewindable, AutoCloseable
    {
        @Override
        public Next<O> next() throws Exception
        {
            return this.held.next();
        }

        @Override
        public void rewind() throws Exception
        {
            this.start.rewind();
        }

        @Override
        public void close() throws Exception
        {
            this.held.close();
        }
    }
}
