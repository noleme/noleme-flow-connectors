package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

/**
 * Reads a value from its JSON, such as a Kafka record.
 */
public record CommonsFromJson() implements Transformer<byte[], JsonNode>
{
    @Override
    public JsonNode transform(byte[] json)
    {
        return Items.EXACT.readTree(json);
    }
}
