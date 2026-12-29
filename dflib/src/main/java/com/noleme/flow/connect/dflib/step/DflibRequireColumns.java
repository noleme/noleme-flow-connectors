package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import org.dflib.DataFrame;

import java.util.List;

/**
 * Fails if a table is missing one of these columns.
 */
public record DflibRequireColumns(List<String> columns) implements Transformer<DataFrame, DataFrame>
{
    public DflibRequireColumns
    {
        columns = List.copyOf(columns);
    }

    @Override
    public DataFrame transform(DataFrame table) throws Exception
    {
        return FlowDataFrame.requireColumns(this.columns.toArray(String[]::new)).transform(table);
    }
}
