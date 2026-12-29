package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;

/** What the pages of an API have. */
final class JsonPages
{
    static final String ITEMS = "The field with the items of a page, as in `results` or `data.orders`. By default, the page is the list itself";

    private JsonPages() {}

    /** @param field empty for a page that is a list. A page without the field has no items */
    static List<JsonNode> items(JsonNode page, Optional<String> field)
    {
        if (field.isEmpty() && !page.isArray())
            throw new IllegalArgumentException("the page isn't a list: set items to the field that has them, among " + page.propertyNames());
        return field.isEmpty() ? page.valueStream().toList() : Items.field(page, field.get()).map(items -> items.valueStream().toList()).orElse(List.of());
    }
}
