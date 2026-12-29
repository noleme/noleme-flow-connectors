package com.noleme.flow.connect.wikidata;

import com.noleme.flow.connect.wikidata.Sparql.Order;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SparqlTest
{
    @Test
    void theQueryOnlyHasWhatIsAskedFor()
    {
        var where = List.of(new WikidataCondition("P131*/P17", Optional.of("Q142")), new WikidataCondition("P297", Optional.of("F\"R\\")), new WikidataCondition("P1082", Optional.empty()));
        assertEquals("""
            SELECT ?item (MAX(?sorted) AS ?order) WHERE {
              VALUES ?class { wd:Q515 wd:Q532 } ?item wdt:P31/wdt:P279* ?class .
              ?item wdt:P131*/wdt:P17 wd:Q142 .
              ?item wdt:P297 "F\\"R\\\\" .
              ?item wdt:P1082 ?any2 .
              ?item wdt:P1082 ?sorted .
              FILTER NOT EXISTS { ?item wdt:P576 ?ended }
            } GROUP BY ?item ORDER BY DESC(?order) ?item LIMIT 10""", Sparql.find(new WikidataFilter(Optional.of(List.of("Q515", "Q532")), Optional.of(where), false), Optional.of(new Order("P1082", true)), 10));
        assertEquals("SELECT DISTINCT ?item WHERE {\n  ?item wdt:P17 ?any0 .\n} LIMIT 5", Sparql.find(new WikidataFilter(Optional.empty(), Optional.of(List.of(new WikidataCondition("P17", Optional.empty()))), true), Optional.empty(), 5));
    }

    @Test
    void aFilterIsWrittenAsItReads()
    {
        assertEquals(
            new WikidataFilter(Optional.of(List.of("Q515")), Optional.of(List.of(new WikidataCondition("P17", Optional.of("Q142")), new WikidataCondition("P30", Optional.of("Q46")))), false),
            WikidataFilter.ofKind("Q515").where("P17", "Q142").where("P30", "Q46")
        );
    }

    /* What isn't an id could be anything else in a query */
    @Test
    void onlyIdsAreWritten()
    {
        assertThrows(IllegalArgumentException.class, () -> Sparql.known(List.of("Q1", "Q1 } #")));
        assertThrows(IllegalArgumentException.class, () -> Sparql.texts(List.of("P1 } #"), "rdfs:label", List.of("en")));
    }
}
