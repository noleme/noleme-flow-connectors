package com.noleme.flow.connect.tablesaw.step;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import tech.tablesaw.api.Table;

import java.util.Map;

/**
 * Streams the rows of a table, each as a map.
 */
public record TablesawStreamRows() implements Transformer<Table, Generator<Map<String, Object>>>
{
    @Override
    public Generator<Map<String, Object>> transform(Table table) throws Exception
    {
        return FlowTablesaw.rows(FlowTablesaw::asMap).transform(table);
    }
}
