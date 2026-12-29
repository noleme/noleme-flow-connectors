package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.wikidata.FlowWikidata;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.Wikidata.Among;
import com.noleme.flow.connect.wikidata.WikidataColumn;
import com.noleme.flow.connect.wikidata.WikidataFilter;
import com.noleme.flow.connect.wikidata.WikidataProperties;
import com.noleme.flow.connect.wikidata.WikidataTrail;
import com.noleme.flow.io.output.Recipient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

final class WikidataSamples
{
    private WikidataSamples() {}

    static Wikidata open()
    {
        return new Wikidata(WikidataProperties.of("en", "city-report/1.0 (https://example.org)"));
    }

    /**
     * The ten largest cities of Italy.
     */
    static Recipient<List<Map<String, Object>>> largestCities(Wikidata wikidata)
    {
        var cities = WikidataFilter.ofKind("Q515").where("P17", "Q38"); // a city, whose country is Italy
        var columns = List.of(new WikidataColumn("population", "P1082", false), new WikidataColumn("place", "P625", false));

        return Flow.from(FlowWikidata.find(wikidata, cities, columns, Optional.of("population desc"), 10)).collect();
    }

    /**
     * Who influenced someone, or taught them.
     */
    static Recipient<List<Map<String, Object>>> influences(Wikidata wikidata, String person)
    {
        return Flow.from(() -> person)
            .pipe(FlowWikidata.search(wikidata, Among.ITEMS, 1))
            .pipe(found -> found.stream().map(item -> item.get("id").toString()).toList())
            .pipe(FlowWikidata.links(wikidata, WikidataTrail.of("P737", "P1066").withDepth(2)))
            .collect()
        ;
    }
}
