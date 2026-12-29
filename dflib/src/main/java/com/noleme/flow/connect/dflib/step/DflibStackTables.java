package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import org.dflib.DataFrame;

import java.util.Collection;

/**
 * Stacks the tables of a stream into one, with the columns of them all. An empty stream gives nothing.
 */
public record DflibStackTables() implements Accumulator<DataFrame, DataFrame>
{
    @Override
    public DataFrame accumulate(Collection<DataFrame> tables) throws Exception
    {
        return FlowDataFrame.concat().accumulate(tables);
    }
}
