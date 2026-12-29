package com.noleme.flow.connect.wikidata.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.wikidata.FlowWikidata;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.WikidataColumn;
import com.noleme.flow.connect.wikidata.WikidataFilter;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Finds the items of some kinds that match conditions, and reads their properties.
 */
public final class WikidataFindItems implements Extractor<Collection<Map<String, Object>>>
{
    private final Extractor<List<Map<String, Object>>> find;

    public WikidataFindItems(
        Wikidata wikidata,
        @JsonUnwrapped WikidataFilter filter,
        @JsonPropertyDescription("The columns to add to `id`, `name` and `description`. `wikidata.search` finds the id of a property") Optional<List<WikidataColumn>> properties,
        @JsonPropertyDescription("One of the columns, such as `population desc` for the largest first. Items without a value for it are left out. By default, the items come in any order") Optional<String> sort,
        @JsonPropertyDescription("How many items to return at most") @JsonProperty(defaultValue = "100") @Limits(min = 1, max = 10_000) int first
    )
    {
        this.find = FlowWikidata.find(wikidata, filter, properties.orElse(List.of()), sort, first);
    }

    @Override
    public Collection<Map<String, Object>> extract() throws Exception
    {
        return this.find.extract();
    }
}
