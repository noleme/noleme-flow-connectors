package com.noleme.flow.connect.commons.generator;

import com.noleme.flow.Endable;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import com.noleme.flow.interruption.InterruptionException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Groups the items of another generator, for steps that handle several at a time.
 * <p>
 * A batch may be smaller than {@code size}: it doesn't wait for a source that has nothing more at hand, such as a quiet
 * topic. The items of a batch are done along with it.
 */
public final class BatchGenerator<T> implements Generator<List<T>>, AutoCloseable
{
    private final Generator<T> items;
    private final int size;
    /* How the other generator stopped, once it did: a batch may have to go first */
    private Optional<Next<List<T>>> over = Optional.empty();

    private BatchGenerator(Generator<T> items, int size)
    {
        if (size < 1)
            throw new IllegalArgumentException("size must be positive, got " + size);
        this.items = items;
        this.size = size;
    }

    /**
     * @return a generator of batches, whose stream may start over if that of {@code items} may, and is told to end if that one can be
     */
    public static <T> Generator<List<T>> of(Generator<T> items, int size)
    {
        var batches = new BatchGenerator<>(items, size);
        return switch (items) {
            case Rewindable start when items instanceof Endable stream -> new SharedBatches<>(batches, start, stream);
            case Rewindable start -> new RewindableBatches<>(batches, start);
            case Endable stream -> new EndableBatches<>(batches, stream);
            default -> batches;
        };
    }

    @Override
    public Next<List<T>> next() throws Exception
    {
        var batch = new ArrayList<T>();
        var callbacks = new ArrayList<Runnable>();
        boolean quiet = false;
        while (this.over.isEmpty() && !quiet && batch.size() < this.size)
        {
            switch (this.nextItem())
            {
                case Next.Item<T>(var value, var onDone) -> {
                    batch.add(value);
                    onDone.ifPresent(callbacks::add);
                }
                case Next.Skip<T>() -> quiet = true;
                case Next.Stop<T>() -> this.over = Optional.of(Next.stop());
                case Next.End<T>() -> this.over = Optional.of(Next.end());
                /* What this batch has so far isn't done, so it comes again */
                case Next.Restart<T>() -> {
                    return Next.restart();
                }
            }
        }
        if (batch.isEmpty())
            return this.over.orElseGet(Next::skip);
        return Next.item(Collections.unmodifiableList(batch)).onDone(() -> callbacks.forEach(Runnable::run));
    }

    @Override
    public void close() throws Exception
    {
        if (this.items instanceof AutoCloseable closeable)
            closeable.close();
    }

    private Next<T> nextItem() throws Exception
    {
        try {
            return this.items.next();
        }
        /* The same as a stop, for a generator: what it gave before goes through */
        catch (InterruptionException _) {
            return Next.stop();
        }
    }

    /** The runtime tells by its type what a stream can do. */
    private interface Batches<T> extends Generator<List<T>>, AutoCloseable
    {
        BatchGenerator<T> batches();

        @Override
        default Next<List<T>> next() throws Exception
        {
            return this.batches().next();
        }

        @Override
        default void close() throws Exception
        {
            this.batches().close();
        }
    }

    private interface StartingOver extends Rewindable
    {
        Rewindable start();

        @Override
        default void rewind() throws Exception
        {
            this.start().rewind();
        }
    }

    /** No batch waits here between two items: what the other generator still gives makes the last ones. */
    private interface Ending extends Endable
    {
        Endable stream();

        @Override
        default void end()
        {
            this.stream().end();
        }
    }

    private record RewindableBatches<T>(BatchGenerator<T> batches, Rewindable start) implements Batches<T>, StartingOver {}

    private record EndableBatches<T>(BatchGenerator<T> batches, Endable stream) implements Batches<T>, Ending {}

    private record SharedBatches<T>(BatchGenerator<T> batches, Rewindable start, Endable stream) implements Batches<T>, StartingOver, Ending {}
}
