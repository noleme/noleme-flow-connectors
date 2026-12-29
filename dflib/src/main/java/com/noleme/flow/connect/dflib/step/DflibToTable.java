package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import com.noleme.flow.connect.module.item.Items;
import org.dflib.DataFrame;

import java.util.Collection;

/**
 * Turns a list into a table, with a column for each field.
 */
public record DflibToTable<C extends Collection<?>>() implements Transformer<C, DataFrame>
{
    @Override
    public DataFrame transform(C items) throws Exception
    {
        return FlowDataFrame.ofMaps().transform(items.stream().map(Items::values).toList());
    }
}
