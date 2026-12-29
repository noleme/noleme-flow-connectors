package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import org.dflib.DataFrame;

import java.util.Map;

/**
 * Streams the rows of a table.
 */
public record DflibStreamRows() implements Transformer<DataFrame, Generator<Map<String, Object>>>
{
    @Override
    public Generator<Map<String, Object>> transform(DataFrame table) throws Exception
    {
        return FlowDataFrame.rows(FlowDataFrame::asMap).transform(table);
    }
}
