package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.FlowGzip;

/**
 * Compresses with gzip.
 */
public record CommonsGzip() implements Transformer<byte[], byte[]>
{
    @Override
    public byte[] transform(byte[] bytes) throws Exception
    {
        return FlowGzip.compress().transform(bytes);
    }
}
