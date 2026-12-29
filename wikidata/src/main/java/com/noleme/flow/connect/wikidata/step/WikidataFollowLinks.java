package com.noleme.flow.connect.wikidata.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.wikidata.FlowWikidata;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.WikidataTrail;

import java.util.Collection;
import java.util.Map;

/**
 * Follows the links of items to others, then the links of those: the nearest ones first, and each one once.
 */
public record WikidataFollowLinks<I>(
    Wikidata wikidata,
    @JsonPropertyDescription("The field that has the id of the item, when it takes more than an id") @JsonProperty(defaultValue = "id") String field,
    @JsonUnwrapped WikidataTrail trail
) implements Transformer<I, Collection<Map<String, Object>>>
{
    @Override
    public Collection<Map<String, Object>> transform(I value) throws Exception
    {
        return FlowWikidata.<Collection<String>>links(this.wikidata, this.trail).transform(WikidataReadItems.idsOf(value, this.field));
    }
}
