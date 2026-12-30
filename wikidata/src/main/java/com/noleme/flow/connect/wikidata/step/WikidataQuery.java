package com.noleme.flow.connect.wikidata.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.wikidata.FlowWikidata;
import com.noleme.flow.connect.wikidata.Wikidata;

import java.util.Collection;
import java.util.Map;

/**
 * Gives the rows of a query in SPARQL. An item is there by its id.
 */
public record WikidataQuery(
    Wikidata wikidata,
    @JsonPropertyDescription("The query, in SPARQL. The usual prefixes, such as `wd:` and `wdt:`, are known. Add a `LIMIT` for it to stay small") String sparql
) implements Extractor<Collection<Map<String, Object>>> {
    @Override
    public Collection<Map<String, Object>> extract() throws Exception
    {
        return FlowWikidata.query(this.wikidata, this.sparql).extract();
    }
}
