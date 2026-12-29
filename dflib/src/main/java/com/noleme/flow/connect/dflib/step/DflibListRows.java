package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import org.dflib.DataFrame;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;

/**
 * Turns a table into a list, with a map for each row.
 */
public record DflibListRows() implements Transformer<DataFrame, Collection<Map<String, Object>>>
{
    @Override
    public Collection<Map<String, Object>> transform(DataFrame table)
    {
        var rows = new ArrayList<Map<String, Object>>();
        for (var row : table)
            rows.add(FlowDataFrame.asMap(row));
        return rows;
    }
}
