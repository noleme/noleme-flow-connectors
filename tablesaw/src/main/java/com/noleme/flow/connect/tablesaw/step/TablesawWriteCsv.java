package com.noleme.flow.connect.tablesaw.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import tech.tablesaw.api.Table;

/**
 * Writes a table as a CSV.
 */
public record TablesawWriteCsv() implements Transformer<Table, byte[]>
{
    @Override
    public byte[] transform(Table table) throws Exception
    {
        return FlowTablesaw.writeCsv().transform(table);
    }
}
