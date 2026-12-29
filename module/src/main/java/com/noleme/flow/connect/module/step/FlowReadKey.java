package com.noleme.flow.connect.module.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.item.Items;

/**
 * Reads the field that items are matched on. Fails if an item doesn't have it.
 */
public record FlowReadKey<I>(String field) implements Transformer<I, String>
{
    @Override
    public String transform(I item)
    {
        return Items.requireKey(item, this.field);
    }
}
