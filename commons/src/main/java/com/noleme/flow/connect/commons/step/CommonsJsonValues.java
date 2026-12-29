package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.io.InputStream;

/**
 * Streams the values of a JSON array, or of a text with one value per line, without loading it whole.
 */
public record CommonsJsonValues() implements Transformer<InputStream, Generator<JsonNode>>
{
    @Override
    public Generator<JsonNode> transform(InputStream content)
    {
        var all = Items.EXACT.forType(JsonNode.class).<JsonNode>readValues(content);
        return new IterableGenerator<>(() -> all);
    }
}
