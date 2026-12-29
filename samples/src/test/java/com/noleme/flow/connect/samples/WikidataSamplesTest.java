package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.WikidataProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WikidataSamplesTest
{
    private FakeWeb web;
    private Wikidata wikidata;
    /* What the service answers, one after the other, then nothing */
    private final Deque<String> answers = new ArrayDeque<>();

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
        this.web.put("/sparql", exchange -> FakeWeb.page(200, "{\"results\":{\"bindings\":[" + (this.answers.isEmpty() ? "" : this.answers.remove()) + "]}}").handle(exchange));
        var usual = WikidataProperties.DEFAULT;
        this.wikidata = new Wikidata(new WikidataProperties("en", "tests", this.web.uri("/sparql"), this.web.uri("/search"), usual.timeout(), usual.attempts(), usual.pause(), usual.longestPause(), usual.itemsPerQuery(), usual.matches(), usual.largestAnswer(), usual.imageWidth(), usual.longestReason()));
    }

    @AfterEach
    void stop()
    {
        this.wikidata.close();
        this.web.close();
    }

    @Test
    void largestCities() throws Exception
    {
        this.answers.add("{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/Q220\"},\"order\":{\"type\":\"literal\",\"value\":\"2748109\",\"datatype\":\"http://www.w3.org/2001/XMLSchema#decimal\"}}");
        var cities = WikidataSamples.largestCities(this.wikidata);
        var found = Runner.SERIAL.run(cities).get(cities);
        assertEquals("{id=Q220, name=Q220, description=null, population=2748109, place=null}", found.getFirst().toString());
        var query = this.query(0);
        assertTrue(query.contains("wd:Q515") && query.contains("?item wdt:P17 wd:Q38 .") && query.endsWith("LIMIT 10"), query);
    }

    @Test
    void influences() throws Exception
    {
        this.web.put("/search?action=wbsearchentities&format=json&type=item&language=en&uselang=en&limit=50&search=Goethe", "{\"search\":[{\"id\":\"Q5879\",\"label\":\"Goethe\"}]}");
        /* How well it is known, then a link, then nothing further */
        this.answers.add("");
        this.answers.add("{\"from\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/Q5879\"},\"link\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/prop/direct/P737\"},\"to\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/Q35802\"}}");
        var links = WikidataSamples.influences(this.wikidata, "Goethe");
        assertEquals(List.of("Q35802"), Runner.SERIAL.run(links).get(links).stream().map(link -> link.get("to")).toList());
        assertTrue(this.query(2).contains("VALUES ?link { wdt:P737 wdt:P1066 }"), this.query(2));
        assertTrue(this.query(3).contains("wd:Q35802"), this.query(3));
    }

    /** What the request that is there asks, among all of them. */
    private String query(int at)
    {
        return URLDecoder.decode(this.web.requests().get(at).body(), StandardCharsets.UTF_8);
    }
}
