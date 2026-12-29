package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.FlowText;

import java.io.InputStream;

/**
 * Streams the lines of a text, in UTF-8.
 */
public record CommonsSplitLines() implements Transformer<InputStream, Generator<String>>
{
    @Override
    public Generator<String> transform(InputStream content) throws Exception
    {
        return FlowText.lines().transform(content);
    }
}
