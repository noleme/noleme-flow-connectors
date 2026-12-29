package com.noleme.flow.connect.module.step;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * Adds the field {@code matches} to an item, with every one that matches, for {@code Window.all()}.
 */
public record FlowAddMatches<I, J>() implements BiTransformer<I, List<J>, JsonNode>
{
    @Override
    public JsonNode transform(I item, List<J> all)
    {
        var with = Items.fields(item).deepCopy();
        var matches = with.putArray("matches");
        all.forEach(other -> matches.add(Items.json(other)));
        return with;
    }
}
