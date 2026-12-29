package com.noleme.flow.connect.wikidata.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.wikidata.FlowWikidata;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.WikidataColumn;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the properties of items whose id is known.
 */
public final class WikidataReadItems<I> implements Transformer<I, Collection<Map<String, Object>>>
{
    private final Transformer<Collection<String>, List<Map<String, Object>>> read;
    private final String field;

    public WikidataReadItems(
        Wikidata wikidata,
        @JsonPropertyDescription("The field that has the id of the item, when it takes more than an id") @JsonProperty(defaultValue = "id") String field,
        @JsonPropertyDescription("The columns to add to `id`, `name` and `description`. `wikidata.search` finds the id of a property") Optional<List<WikidataColumn>> properties
    )
    {
        this.read = FlowWikidata.read(wikidata, properties.orElse(List.of()));
        this.field = field;
    }

    @Override
    public Collection<Map<String, Object>> transform(I value) throws Exception
    {
        return this.read.transform(idsOf(value, this.field));
    }

    /** Those of a table or of a list, whether it has ids or items with one. */
    static List<String> idsOf(Object value, String field)
    {
        return Items.each(value).stream().map(one -> {
            var item = Items.json(one);
            return item.isValueNode() ? item.asString().strip() : Items.requireKey(item, field);
        }).distinct().toList();
    }
}
