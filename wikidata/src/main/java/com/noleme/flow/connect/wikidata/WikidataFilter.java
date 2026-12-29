package com.noleme.flow.connect.wikidata;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Which items to find: {@code WikidataFilter.ofKind("Q515").where("P17", "Q142")} is for the cities of France.
 */
public record WikidataFilter(
    @JsonPropertyDescription("The kinds of items, such as `Q515` for cities or `Q5` for people. Their subclasses count too") Optional<List<String>> is,
    @JsonPropertyDescription("What the items need. All of these have to match") Optional<List<WikidataCondition>> where,
    @JsonPropertyDescription("Includes what has ended, such as former countries") @JsonProperty(defaultValue = "false") boolean former
)
{
    public WikidataFilter
    {
        is = is.map(kinds -> kinds.stream().map(Sparql::requireItem).toList());
        where = where.map(List::copyOf);
        if (Stream.of(is, where).allMatch(one -> one.isEmpty() || one.get().isEmpty()))
            throw new IllegalArgumentException("is or where has to tell which items to find");
    }

    public static WikidataFilter ofKind(String kind)
    {
        return new WikidataFilter(Optional.of(List.of(kind)), Optional.empty(), false);
    }

    /** The same, for the items that also have that value. */
    public WikidataFilter where(String property, String value)
    {
        var all = Stream.concat(this.where.stream().flatMap(List::stream), Stream.of(new WikidataCondition(property, Optional.of(value)))).toList();
        return new WikidataFilter(this.is, Optional.of(all), this.former);
    }
}
