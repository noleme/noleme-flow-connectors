package com.noleme.flow.connect.module.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

/**
 * Takes one field of an item. Fails if the item doesn't have it.
 */
public record FlowReadField<I>(
    @JsonPropertyDescription("The field to read, such as `customer`. Use `customer.name` for a nested field, or `tags.0` for the first item of a list") String field
) implements Transformer<I, Object> {
    @Override
    public Object transform(I item)
    {
        return Items.plain(of(item, this.field));
    }

    static JsonNode of(Object item, String path)
    {
        return Items.field(item, path).orElseThrow(() -> new IllegalArgumentException("there is no field " + path + " in " + Items.json(item)));
    }
}
