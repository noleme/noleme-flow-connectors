package com.noleme.flow.connect.wikidata;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.Optional;

/**
 * What an item needs to be found.
 */
public record WikidataCondition(
    @JsonPropertyDescription("The property, such as `P30` for the continent. `P131*` follows it any number of times, for what is in a region, or in a part of it") String property,
    @JsonPropertyDescription("Its value: the id of an item, such as `Q46` for Europe, or a text, such as `FR` for a country code. By default, any value") Optional<String> value
) {
    public WikidataCondition
    {
        Sparql.requirePath(property);
    }
}
