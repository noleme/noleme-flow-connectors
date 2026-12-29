package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import org.dflib.DataFrame;

/**
 * Writes a table as a CSV, in UTF-8.
 */
public record DflibWriteCsv() implements Transformer<DataFrame, byte[]>
{
    @Override
    public byte[] transform(DataFrame table) throws Exception
    {
        return FlowDataFrame.writeCsv().transform(table);
    }
}
