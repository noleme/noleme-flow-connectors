package com.noleme.flow.connect.commons.generator;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;

import java.util.Iterator;

/**
 * Streams the elements of a collection, or of anything iterable.
 */
public final class IterableGenerator<T> implements Generator<T>
{
    private final Iterator<T> iterator;

    public IterableGenerator(Iterable<T> iterable)
    {
        this.iterator = iterable.iterator();
    }

    @Override
    public Next<T> next()
    {
        return this.iterator.hasNext() ? Next.item(this.iterator.next()) : Next.end();
    }
}
