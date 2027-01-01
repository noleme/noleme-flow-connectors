package com.noleme.flow.connect.module.internal;

import com.noleme.flow.Endable;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import com.noleme.flow.connect.module.run.Pace;

import java.util.function.Supplier;

/**
 * A stream that goes at the pace that someone wants.
 * <p>
 * It can always be told to end, even around a stream that can't. That one goes on to its own end, whatever its pace was, or stops there
 * if it has none.
 */
public final class Held<O> implements Generator<O>, Endable, AutoCloseable
{
    private final Generator<O> stream;
    private final boolean isEndless;
    private final Supplier<Pace> pace;
    private boolean isTold;

    private Held(Generator<O> stream, boolean isEndless, Supplier<Pace> pace)
    {
        this.stream = stream;
        this.isEndless = isEndless;
        this.pace = pace;
    }

    public static <O> Generator<O> of(Generator<O> stream, boolean isEndless, Supplier<Pace> pace)
    {
        var held = new Held<>(stream, isEndless, pace);
        return stream instanceof Rewindable start ? new FromTheStart<>(held, start) : held;
    }

    @Override
    public Next<O> next() throws Exception
    {
        return switch (this.wanted()) {
            case GO_ON -> this.stream.next();
            case WAIT -> {
                Thread.sleep(HeldProperties.DEFAULT.betweenLooks());
                yield Next.skip();
            }
            case STOP -> {
                if (!(this.stream instanceof Endable))
                    yield Next.stop();
                /* It may still have to give what it took */
                this.end();
                yield this.stream.next();
            }
        };
    }

    private Pace wanted()
    {
        var wanted = this.pace.get();
        if (!this.isTold || wanted == Pace.STOP)
            return wanted;
        return this.isEndless ? Pace.STOP : Pace.GO_ON;
    }

    /** By the runtime, or once someone ends this stream: the stream is only told once. */
    @Override
    public void end()
    {
        if (this.isTold)
            return;
        this.isTold = true;
        if (this.stream instanceof Endable endable)
            endable.end();
    }

    @Override
    public void close() throws Exception
    {
        if (this.stream instanceof AutoCloseable closeable)
            closeable.close();
    }

    /** The runtime takes a stream for one that can start over by its type. */
    private record FromTheStart<O>(Held<O> held, Rewindable start) implements Generator<O>, Rewindable, Endable, AutoCloseable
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
        public void end()
        {
            this.held.end();
        }

        @Override
        public void close() throws Exception
        {
            this.held.close();
        }
    }
}
