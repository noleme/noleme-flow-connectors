package com.noleme.flow.connect.module.step;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.util.Optional;

/**
 * Merges the fields of an item with those of the last one that matches, for {@code Window.latest()}. Without a match, the item is as it was.
 */
public record FlowMergeLatest<I, J>() implements BiTransformer<I, Optional<J>, JsonNode>
{
    @Override
    public JsonNode transform(I item, Optional<J> last)
    {
        return last.map(other -> Items.merged(Items.fields(item), Items.fields(other))).orElseGet(() -> Items.fields(item));
    }
}
