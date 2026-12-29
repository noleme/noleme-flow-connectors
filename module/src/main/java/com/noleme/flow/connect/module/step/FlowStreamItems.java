package com.noleme.flow.connect.module.step;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;

/**
 * Streams the items of a list.
 */
public record FlowStreamItems<C extends Iterable<T>, T>() implements Transformer<C, Generator<T>>
{
    @Override
    public Generator<T> transform(C items)
    {
        var all = items.iterator();
        return () -> all.hasNext() ? Next.item(all.next()) : Next.end();
    }
}
