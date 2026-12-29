package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.Transformer;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Turns a text into an open file, in UTF-8.
 */
public record CommonsOpenText() implements Transformer<String, InputStream>
{
    @Override
    public InputStream transform(String text)
    {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
