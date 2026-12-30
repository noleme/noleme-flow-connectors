package com.noleme.flow.connect.wikidata.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.wikidata.FlowWikidata;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.Wikidata.Among;

import java.util.Collection;
import java.util.Map;

/**
 * Finds items by their name, or the properties that other steps ask for.
 */
public record WikidataSearch<I>(
    Wikidata wikidata,
    @JsonPropertyDescription("What to look for: `ITEMS`, such as people and places, or `PROPERTIES`, such as `influenced by`") @JsonProperty(defaultValue = "ITEMS") Among among,
    @JsonPropertyDescription("How many to return at most. Items with that exact name come first, and the best known before the others") @JsonProperty(defaultValue = "5") @Limits(min = 1, max = 50) int first
) implements Transformer<I, Collection<Map<String, Object>>> {
    @Override
    public Collection<Map<String, Object>> transform(I name) throws Exception
    {
        return FlowWikidata.search(this.wikidata, this.among, this.first).transform(name.toString());
    }
}
