package com.noleme.flow.connect.module.step;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

/**
 * Merges the fields of two items into one.
 */
public record FlowMergeItems<I, J>() implements BiTransformer<I, J, JsonNode>
{
    @Override
    public JsonNode transform(I item, J other)
    {
        return Items.merged(Items.fields(item), Items.fields(other));
    }
}
