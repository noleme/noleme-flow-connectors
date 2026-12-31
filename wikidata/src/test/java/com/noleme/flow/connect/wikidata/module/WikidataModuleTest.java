package com.noleme.flow.connect.wikidata.module;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.FakeWeb.Request;
import com.noleme.flow.connect.wikidata.Wikidata;
import com.noleme.flow.connect.wikidata.Wikidata.Among;
import com.noleme.flow.connect.wikidata.WikidataColumn;
import com.noleme.flow.connect.wikidata.WikidataFilter;
import com.noleme.flow.connect.wikidata.WikidataProperties;
import com.noleme.flow.connect.wikidata.WikidataTrail;
import com.noleme.flow.connect.wikidata.step.WikidataFindItems;
import com.noleme.flow.connect.wikidata.step.WikidataFollowLinks;
import com.noleme.flow.connect.wikidata.step.WikidataQuery;
import com.noleme.flow.connect.wikidata.step.WikidataReadItems;
import com.noleme.flow.connect.wikidata.step.WikidataSearch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WikidataModuleTest
{
    private FakeWeb web;
    private Wikidata wikidata;
    /* What the service answers, one after the other */
    private final Deque<String> answers = new ArrayDeque<>();

    private static final String COUNTRY = "P17";
    private static final String INFLUENCED_BY = "P737";

    @BeforeEach
    void start() throws IOException
    {
        this.web = new FakeWeb();
        this.web.put("/sparql", exchange -> FakeWeb.page(200, this.answers.isEmpty() ? rows() : this.answers.remove()).handle(exchange));
        this.wikidata = new Wikidata(this.asked(Duration.ofSeconds(5)));
    }

    @AfterEach
    void stop()
    {
        this.wikidata.close();
        this.web.close();
    }

    @Test
    void aRowHasTheNamesOfWhatItIsAbout() throws Exception
    {
        this.answers.add(rows(row("item", entity("Q90"), "order", literal("2103778.0", "decimal")), row("item", entity("Q64"))));
        /* Two populations: the row has the one that it is sorted by */
        this.answers.add(rows(
            row("item", entity("Q90"), "column", literal("0", "integer"), "value", entity("Q142")),
            row("item", entity("Q90"), "column", literal("1", "integer"), "value", literal("950000", "decimal")),
            row("item", entity("Q90"), "column", literal("4", "integer"), "value", literal("950000", "decimal")),
            row("item", entity("Q90"), "column", literal("4", "integer"), "value", literal("2103778.0", "decimal")),
            row("item", entity("Q90"), "column", literal("1", "integer"), "value", literal("2103778.0", "decimal")),
            row("item", entity("Q90"), "column", literal("2", "integer"), "value", literal("Point(2.35 48.85)", "wktLiteral")),
            row("item", entity("Q90"), "column", literal("3", "integer"), "value", entity("Q72")),
            row("item", entity("Q90"), "column", literal("3", "integer"), "value", entity("Q64"))
        ));
        /* In French, in all languages, in English, and none at all */
        this.answers.add(rows(
            row("item", entity("Q90"), "text", text("Paris!", "en")), row("item", entity("Q90"), "text", text("Paris", "fr")),
            row("item", entity("Q142"), "text", text("France", "mul")), row("item", entity("Q142"), "text", text("The France", "en")),
            row("item", entity("Q64"), "text", text("Berlin", "en"))
        ));
        this.answers.add(rows(row("item", entity("Q90"), "text", text("capitale de la France", "fr"))));

        var columns = List.of(new WikidataColumn("country", COUNTRY, false), new WikidataColumn("population", "P1082", false), new WikidataColumn("place", "P625", false), new WikidataColumn("twins", "P190", true), new WikidataColumn("counts", "P1082", true));
        var found = new WikidataFindItems(this.wikidata, WikidataFilter.ofKind("Q515"), Optional.of(columns), Optional.of("population DESC"), 2).extract();

        assertEquals(List.of("id", "name", "description", "country", "population", "place", "twins", "counts"), List.copyOf(found.iterator().next().keySet()));
        assertEquals("[{id=Q90, name=Paris, description=capitale de la France, country=France, population=2103778, place={latitude=48.85, longitude=2.35}, twins=[Berlin, Q72], counts=[950000, 2103778]}, "
            + "{id=Q64, name=Berlin, description=null, country=null, population=null, place=null, twins=[], counts=[]}]", told(found));
        assertEquals("tests/1.0", this.web.requests().getFirst().headers().get("User-agent").getFirst());
    }

    /* Spinoza <- Goethe <- Nietzsche <- Spinoza goes round: each link is there once */
    @Test
    void linksAreFollowedOnce() throws Exception
    {
        this.answers.add(rows(link("Q1", "Q2"), link("Q1", "Q3")));
        this.answers.add(rows(link("Q2", "Q1"), link("Q3", "Q4")));
        this.answers.add(rows(link("Q4", "Q2")));
        this.answers.add(rows(row("item", entity("Q1"), "text", text("Goethe", "fr")), row("item", entity(INFLUENCED_BY), "text", text("influencé par", "fr"))));
        var links = new WikidataFollowLinks<>(this.wikidata, "id", new WikidataTrail(Optional.of(List.of(INFLUENCED_BY)), 4, false, 200, false)).transform(List.of(Map.of("id", "Q1"), "Q1"));

        assertEquals(List.of("Q1-Q2", "Q1-Q3", "Q2-Q1", "Q3-Q4", "Q4-Q2"), links.stream().map(link -> link.get("from") + "-" + link.get("to")).toList());
        assertEquals("{from=Q1, from_name=Goethe, link=P737, link_name=influencé par, to=Q2, to_name=Q2}", links.iterator().next().toString());
        assertEquals(List.of("wd:Q1", "wd:Q2 wd:Q3", "wd:Q4"), this.queries().stream().limit(3).map(query -> query.replaceAll("(?s).*VALUES \\?from \\{ (.*?) }.*", "$1")).toList());
    }

    @Test
    void theNearestLinksComeFirstWhenThereAreTooMany() throws Exception
    {
        this.answers.add(rows(link("Q2", "Q1"), link("Q3", "Q1")));
        this.answers.add(rows(link("Q4", "Q2"), link("Q5", "Q3")));
        var links = new WikidataFollowLinks<>(this.wikidata, "id", new WikidataTrail(Optional.empty(), 6, true, 3, false)).transform("Q1");

        assertEquals(List.of("Q2-Q1", "Q3-Q1", "Q4-Q2"), links.stream().map(link -> link.get("from") + "-" + link.get("to")).toList());
        assertTrue(this.queries().get(1).contains("VALUES ?to { wd:Q2 wd:Q3 }"));
        /* It has all that it can give: the names are what it asks for next */
        assertTrue(this.queries().get(2).contains("rdfs:label"));
    }

    /* Of several pictures, the same one each time. One that isn't a file of Commons can't be made small */
    @Test
    void linksCanHaveThePicturesOfWhatTheyLink() throws Exception
    {
        this.answers.add(rows(link("Q1", "Q2"), link("Q1", "Q3")));
        var files = "http://commons.wikimedia.org/wiki/Special:FilePath/";
        this.answers.add(rows(
            row("item", entity("Q1"), "column", literal("0", "integer"), "value", address(files + "b%20c.jpg")),
            row("item", entity("Q1"), "column", literal("0", "integer"), "value", address(files + "a%20b.jpg")),
            row("item", entity("Q2"), "column", literal("0", "integer"), "value", address("http://example.org/c.jpg"))
        ));
        var links = List.copyOf(new WikidataFollowLinks<>(this.wikidata, "id", new WikidataTrail(Optional.empty(), 1, false, 5, true)).transform("Q1"));

        assertEquals("https://commons.wikimedia.org/wiki/Special:FilePath/a%20b.jpg?width=120", links.getFirst().get("from_image"));
        assertTrue(links.getFirst().containsKey("to_image"));
        assertEquals(Arrays.asList(null, null), links.stream().map(link -> link.get("to_image")).toList());
    }

    @Test
    void whatAQueryGivesIsReadWithItsTypes() throws Exception
    {
        this.answers.add("""
            {"results":{"bindings":[{"item":{"type":"uri","value":"http://www.wikidata.org/entity/Q937"},"born":{"type":"literal","value":"1879-03-14T00:00:00Z","datatype":"http://www.w3.org/2001/XMLSchema#dateTime"},\
            "died":{"type":"uri","value":"http://www.wikidata.org/.well-known/genid/3f"},"size":{"type":"literal","value":"+1.750","datatype":"http://www.w3.org/2001/XMLSchema#decimal"},\
            "sure":{"type":"literal","value":"true","datatype":"http://www.w3.org/2001/XMLSchema#boolean"},"image":{"type":"uri","value":"http://commons.wikimedia.org/a.jpg"},\
            "crater":{"type":"literal","value":"<http://www.wikidata.org/entity/Q405> Point(1 2)","datatype":"http://www.opengis.net/ont/geosparql#wktLiteral"}}]}}""");
        assertEquals("[{item=Q937, born=1879-03-14, size=1.75, sure=true, image=http://commons.wikimedia.org/a.jpg, crater=<http://www.wikidata.org/entity/Q405> Point(1 2)}]", told(new WikidataQuery(this.wikidata, "SELECT …").extract()));
    }

    @Test
    void aNameIsSearchedFor() throws Exception
    {
        this.web.put("/search?action=wbsearchentities&format=json&type=property&language=fr&uselang=fr&limit=2&search=n%C3%A9+%26+mort", """
            {"search":[{"id":"P19","label":"lieu de naissance","description":"où"},{"id":"P20"}]}""");
        assertEquals("[{id=P19, name=lieu de naissance, description=où}, {id=P20, name=P20, description=null}]", told(new WikidataSearch<>(this.wikidata, Among.PROPERTIES, 2).transform("né & mort")));
    }

    /* As Wikidata gives them: a given name, then what is called so in Albanian, then the one that everybody means */
    @Test
    void theBestKnownItemWithThatNameComesFirst() throws Exception
    {
        this.web.put("/search?action=wbsearchentities&format=json&type=item&language=fr&uselang=fr&limit=50&search=java", """
            {"search":[{"id":"Q1","label":"Java","match":{"language":"en","text":"Java"}},{"id":"Q2","label":"semaine","match":{"language":"sq","text":"java"}},\
            {"id":"Q3","label":"Java","match":{"language":"mul","text":"JAVA"}},{"id":"Q4","label":"JavaScript","match":{"language":"fr","text":"JavaScript"}}]}""");
        this.answers.add(rows(row("item", entity("Q2"), "known", literal("227", "integer")), row("item", entity("Q3"), "known", literal("171.0", "decimal")), row("item", entity("Q4"), "known", literal("300", "integer"))));
        assertEquals(List.of("Q3", "Q1", "Q4"), new WikidataSearch<>(this.wikidata, Among.ITEMS, 3).transform("java").stream().map(found -> found.get("id")).toList());
        this.web.put("/search?action=wbsearchentities&format=json&type=item&language=fr&uselang=fr&limit=50&search=nobody", "{\"search\":[]}");
        assertEquals(List.of(), new WikidataSearch<>(this.wikidata, Among.ITEMS, 3).transform("nobody"));
    }

    @Test
    void itWaitsWhenItIsToldTo() throws Exception
    {
        this.web.put("/sparql", exchange -> {
            boolean isFirst = this.web.requests().size() == 1;
            exchange.getResponseHeaders().add("Retry-After", "1");
            FakeWeb.page(isFirst ? 429 : 200, isFirst ? "slow down" : rows(row("n", literal("1", "integer")))).handle(exchange);
        });
        long start = System.nanoTime();
        assertEquals("[{n=1}]", told(new WikidataQuery(this.wikidata, "SELECT …").extract()));
        assertTrue(System.nanoTime() - start >= 1_000_000_000L);
        assertEquals(2, this.web.requests().size());
    }

    /* It's a 200 */
    @Test
    void aSearchThatIsTooBusyIsAskedAgain() throws Exception
    {
        this.web.put("/search?action=wbsearchentities&format=json&type=property&language=fr&uselang=fr&limit=1&search=father", exchange -> {
            exchange.getResponseHeaders().add("Retry-After", "0");
            FakeWeb.page(200, this.web.requests().size() == 1 ? "{\"error\":{\"code\":\"cirrussearch-too-busy-error\",\"info\":\"Search is currently too busy.\"}}" : "{\"search\":[{\"id\":\"P22\",\"label\":\"père\"}]}").handle(exchange);
        });
        var search = new WikidataSearch<>(this.wikidata, Among.PROPERTIES, 1);
        assertEquals("P22", search.transform("father").iterator().next().get("id"));

        this.web.put("/search?action=wbsearchentities&format=json&type=property&language=fr&uselang=fr&limit=1&search=x", "{\"error\":{\"code\":\"unknown_language\",\"info\":\"No such language\"}}");
        assertEquals("Wikidata can't search for x: No such language", assertThrows(IllegalArgumentException.class, () -> search.transform("x")).getMessage());
        assertEquals(3, this.web.requests().size());
    }

    @Test
    void aQueryThatIsRefusedTellsWhy()
    {
        this.web.put("/sparql", FakeWeb.page(400, """
            {"errorType":"parse_error","message":"Encountered \\"}\\" at line 1, column 30.\\nWas expecting one of:\\n <IRIref>"}"""));
        var query = new WikidataQuery(this.wikidata, "SELECT ?x WHERE { ?x wdt:P31 }");
        assertEquals("Wikidata answers 400: Encountered \"}\" at line 1, column 30.", assertThrows(IOException.class, query::extract).getMessage());
        this.web.put("/sparql", FakeWeb.page(500, "x".repeat(1_000)));
        assertEquals("Wikidata answers 500: " + "x".repeat(300) + "…", assertThrows(IOException.class, query::extract).getMessage());
    }

    @Test
    void aFlowOnlyWritesWhatItNeeds()
    {
        var checked = new FlowTypes(List.of(new WikidataModule())).check(FlowDefinition.ofYaml("""
            connections:
              facts: { type: wikidata, config: {} }
            steps:
              countries: { type: wikidata.find, connection: facts, config: { is: [Q6256] } }
              french: { type: wikidata.find, connection: facts, config: { where: [{ property: P17, value: Q142 }] } }
              names: { type: wikidata.read, connection: facts, in: countries }
              links: { type: wikidata.links, connection: facts, in: countries }
              nothing: { type: wikidata.find, connection: facts }
            """));
        assertEquals(List.of(Optional.of("nothing")), checked.problems().stream().map(Problem::step).toList());
    }

    /* What isn't an id could be anything else in a query */
    @Test
    void onlyIdsGoInAQuery()
    {
        assertRefused("Paris isn't the id of an item", () -> WikidataFilter.ofKind("Paris"));
        assertRefused("P17 } # isn't a property", () -> new WikidataColumn("country", "P17 } #", false));
        assertRefused("P31* isn't the id of a property", () -> new WikidataFollowLinks<>(this.wikidata, "id", new WikidataTrail(Optional.of(List.of("P31*")), 1, false, 5, false)));
        assertRefused("Q1 } isn't the id of an item", () -> new WikidataReadItems<>(this.wikidata, "id", Optional.empty()).transform("Q1 }"));
        assertRefused("is or where has to tell", () -> new WikidataFilter(Optional.empty(), Optional.of(List.of()), false));
        assertRefused("sort is by size, and there is no such column in properties. They are country", () -> new WikidataFindItems(this.wikidata, WikidataFilter.ofKind("Q515"), Optional.of(List.of(new WikidataColumn("country", COUNTRY, false))), Optional.of("size desc"), 5));
        assertRefused("each row already has a column name", () -> new WikidataColumn("name", COUNTRY, false));
        assertRefused("two columns are named country", () -> new WikidataReadItems<>(this.wikidata, "id", Optional.of(List.of(new WikidataColumn("country", COUNTRY, false), new WikidataColumn("country", "P27", false)))));
        assertRefused("fr\" isn't the code of a language", () -> WikidataProperties.of("fr\"", "tests"));
        assertFalse(this.web.requests().stream().anyMatch(request -> request.method().equals("POST")));
    }

    /* The first letters come at once: the time is for the whole answer */
    @Test
    void anAnswerThatIsTooSlowIsNotWaitedFor() throws Exception
    {
        this.web.put("/sparql", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            LockSupport.parkNanos(Duration.ofSeconds(2).toNanos());
        });
        try (var hurried = new Wikidata(this.asked(Duration.ofMillis(200)))) {
            assertEquals("Wikidata takes more than 0.2 s to answer", assertThrows(IOException.class, () -> new WikidataQuery(hurried, "SELECT …").extract()).getMessage());
        }
    }

    @Test
    void anAnswerThatIsCutIsNotAShortOne()
    {
        this.web.put("/sparql", FakeWeb.cut(200, "{"));
        var why = assertThrows(IOException.class, () -> new WikidataQuery(this.wikidata, "SELECT …").extract()).getMessage();
        assertTrue(why.startsWith("Wikidata can't be read, or answers with more than "), why);
    }

    private WikidataProperties asked(Duration timeout)
    {
        var usual = WikidataProperties.DEFAULT;
        return new WikidataProperties("fr", "tests/1.0", this.web.uri("/sparql"), this.web.uri("/search"), timeout, usual.attempts(), usual.pause(), usual.longestPause(), usual.itemsPerQuery(), usual.matches(), usual.largestAnswer(), usual.imageWidth(), usual.longestReason());
    }

    private static void assertRefused(String why, org.junit.jupiter.api.function.Executable made)
    {
        var refused = assertThrows(IllegalArgumentException.class, made);
        assertTrue(refused.getMessage().startsWith(why), refused.getMessage());
    }

    private List<String> queries()
    {
        return this.web.requests().stream().map(Request::body).map(body -> URLDecoder.decode(body.substring("query=".length()), StandardCharsets.UTF_8)).toList();
    }

    private static String told(Collection<Map<String, Object>> rows)
    {
        /* A place has its two numbers in any order */
        return rows.toString().replaceAll("\\{longitude=([^,}]+), latitude=([^,}]+)}", "{latitude=$2, longitude=$1}");
    }

    private static String rows(String... rows)
    {
        return "{\"results\":{\"bindings\":[" + String.join(",", rows) + "]}}";
    }

    private static String row(String... namesAndTerms)
    {
        return Arrays.stream(namesAndTerms).gather(java.util.stream.Gatherers.windowFixed(2)).map(pair -> "\"" + pair.getFirst() + "\":" + pair.getLast()).collect(Collectors.joining(",", "{", "}"));
    }

    private static String link(String from, String to)
    {
        return row("from", entity(from), "link", "{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/prop/direct/" + INFLUENCED_BY + "\"}", "to", entity(to));
    }

    private static String entity(String id)
    {
        return address("http://www.wikidata.org/entity/" + id);
    }

    private static String address(String address)
    {
        return "{\"type\":\"uri\",\"value\":\"" + address + "\"}";
    }

    private static String text(String text, String language)
    {
        return "{\"type\":\"literal\",\"value\":\"" + text + "\",\"xml:lang\":\"" + language + "\"}";
    }

    private static String literal(String value, String type)
    {
        return "{\"type\":\"literal\",\"value\":\"" + value + "\",\"datatype\":\"http://www.w3.org/2001/XMLSchema#" + type + "\"}";
    }
}
