package com.noleme.flow.connect.wikidata;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.HashSet;
import java.util.List;

/**
 * A column of the rows about some items, and the property that it is made of.
 */
public record WikidataColumn(
    @JsonPropertyDescription("The name of the column, such as `population`") String name,
    @JsonPropertyDescription("The property, such as `P1082`. Use `/` to go through another item, as in `P19/P625` for the location of the place of birth") String property,
    @JsonPropertyDescription("Returns every value as a list, instead of a single one") @JsonProperty(defaultValue = "false") boolean all
) {
    private static final List<String> TAKEN = List.of("id", "name", "description");

    public WikidataColumn
    {
        Sparql.requirePath(property);
        if (TAKEN.contains(name))
            throw new IllegalArgumentException("each row already has a column " + name);
    }

    static List<WikidataColumn> distinct(List<WikidataColumn> columns)
    {
        var names = new HashSet<String>();
        for (var column : columns)
        {
            if (!names.add(column.name()))
                throw new IllegalArgumentException("two columns are named " + column.name());
        }
        return List.copyOf(columns);
    }
}
