package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.item.Items;

import java.nio.charset.StandardCharsets;

/**
 * Writes a value as JSON.
 */
public record CommonsToJson<I>() implements Transformer<I, byte[]>
{
    @Override
    public byte[] transform(I value)
    {
        return Items.json(value).toString().getBytes(StandardCharsets.UTF_8);
    }
}
