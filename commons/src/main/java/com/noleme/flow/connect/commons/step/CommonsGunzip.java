package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.FlowGzip;

import java.io.InputStream;

/**
 * Decompresses gzip, as it is read.
 */
public record CommonsGunzip() implements Transformer<InputStream, InputStream>
{
    @Override
    public InputStream transform(InputStream content) throws Exception
    {
        return FlowGzip.decompress().transform(content);
    }
}
