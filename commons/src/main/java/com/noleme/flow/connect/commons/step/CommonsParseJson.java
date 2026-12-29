package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.io.InputStream;

/**
 * Reads a whole content as one JSON value.
 */
public record CommonsParseJson() implements Transformer<InputStream, JsonNode>
{
    @Override
    public JsonNode transform(InputStream content)
    {
        return Items.EXACT.readTree(content);
    }
}
