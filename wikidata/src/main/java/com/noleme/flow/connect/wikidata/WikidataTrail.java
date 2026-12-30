package com.noleme.flow.connect.wikidata;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.settings.Limits;

import java.util.List;
import java.util.Optional;

/**
 * Which links to follow from an item, and how far.
 */
public record WikidataTrail(
    @JsonPropertyDescription("The properties to follow, such as `P737` for `influenced by`. By default, all those that lead to an item") Optional<List<String>> properties,
    @JsonPropertyDescription("How many links away from the first items to go") @Limits(min = 1, max = 6) int depth,
    @JsonPropertyDescription("Follows the links that lead to an item, instead of those that start from it") boolean backwards,
    @JsonPropertyDescription("How many links to return at most, the nearest first") @Limits(min = 1, max = 5_000) int most,
    @JsonPropertyDescription("Adds the address of a picture of each item, if it has one, in `from_image` and `to_image`. `chart.network` draws them") boolean images
) {
    /** All links, one step away. */
    public static final WikidataTrail DEFAULT = new WikidataTrail(Optional.empty(), 1, false, 200, false);

    public WikidataTrail
    {
        properties = properties.map(ids -> ids.stream().map(Sparql::requireProperty).toList());
    }

    /** The links of these properties, one step away. */
    public static WikidataTrail of(String... properties)
    {
        return new WikidataTrail(Optional.of(List.of(properties)), DEFAULT.depth, DEFAULT.backwards, DEFAULT.most, DEFAULT.images);
    }

    /** The same, up to that many steps away. */
    public WikidataTrail withDepth(int depth)
    {
        return new WikidataTrail(this.properties, depth, this.backwards, this.most, this.images);
    }
}
