package com.noleme.flow.connect.module.step;

import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The items of a list, to look up by the value of a field.
 *
 * @param all the list they come from
 */
record ByKey(Collection<?> all, Map<String, List<ObjectNode>> items)
{
    static ByKey of(Collection<?> all, String name)
    {
        requireKey(all, name);
        Map<String, List<ObjectNode>> items = new HashMap<>();
        for (Object item : all)
        {
            var fields = Items.fields(item);
            Items.key(fields, name).ifPresent(key -> items.computeIfAbsent(key, _ -> new ArrayList<>()).add(fields));
        }
        return new ByKey(all, items);
    }

    /** Those whose key is what the item has in this field. None for an item without it. */
    List<ObjectNode> of(ObjectNode item, String name)
    {
        return Items.key(item, name).map(this.items::get).orElse(List.of());
    }

    /** Otherwise a typo would look as if nothing matched. */
    static void requireKey(Collection<?> items, String name)
    {
        if (!items.isEmpty() && items.stream().allMatch(item -> Items.key(item, name).isEmpty()))
            throw new IllegalArgumentException("no item has a value in the field " + name + ", as in " + Items.json(items.iterator().next()));
    }
}
