package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.interruption.InterruptionException;
import org.dflib.DataFrame;

import java.util.Collection;

/**
 * Turns the items of a stream into a table, with a column for each field. An empty stream gives nothing: there would be no column.
 */
public record DflibGatherTable<I>() implements Accumulator<I, DataFrame>
{
    @Override
    public DataFrame accumulate(Collection<I> items) throws Exception
    {
        if (items.isEmpty())
            throw InterruptionException.interrupt();
        return new DflibToTable<>().transform(items);
    }
}
