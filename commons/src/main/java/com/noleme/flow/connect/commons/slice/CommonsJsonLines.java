package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.slice.Slice;

import java.nio.charset.StandardCharsets;
import java.util.Collection;

/**
 * Writes the items of a list as JSON, one per line. An empty list gives nothing, rather than an empty content.
 */
public final class CommonsJsonLines<C extends Collection<?>> extends Slice<FlowOut<C>, FlowOut<byte[]>>
{
    public CommonsJsonLines()
    {
        super("json lines");
    }

    @Override
    protected FlowOut<byte[]> define(FlowOut<C> items)
    {
        return items.interruptIf(Collection::isEmpty).pipe(CommonsJsonLines::written);
    }

    private static byte[] written(Collection<?> items)
    {
        var lines = new StringBuilder();
        items.forEach(item -> lines.append(Items.json(item)).append('\n'));
        return lines.toString().getBytes(StandardCharsets.UTF_8);
    }
}
