package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.workspace.Workspace;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The flows that the playground comes with: blueprints, and the workspaces of the demo. */
abstract class SampleTests extends RunningPlayground
{
    /* Each after those whose results it reads */
    private static final List<String> SHOP = List.of("night-run", "refresh-prices", "load-orders", "sales-report", "take-order");

    /* They read open data: only what the check tells is known without a network */
    @Test
    void theSamplesHaveNoProblem()
    {
        for (var workspace : Map.of("demo", 6, "open-data", 15).entrySet())
        {
            List<String> samples = request().get("/api/flows?workspace=" + workspace.getKey()).then().statusCode(200).extract().path("payload.items.id");
            assertEquals(workspace.getValue(), samples.size());
            for (var id : samples)
                request().body(Map.of("yaml", this.flows.find(id).orElseThrow().yaml())).post("/api/check?workspace=" + workspace.getKey()).then().body("payload.problems", equalTo(List.of()));
        }
    }

    /* Each of their steps names its own, or adding a second database would stop them all */
    @Test
    void theSamplesStillWorkWithMoreConnections()
    {
        var other = this.workspace("connections:\n" + Stream.of("files", "http", "jdbc", "kafka", "s3", "wikidata").map(type -> "  other-" + type + ": { type: " + type + ", config: {} }\n").collect(Collectors.joining()));
        var yamls = new ArrayList<>(request().get("/api/blueprints").then().statusCode(200).extract().<List<String>>path("payload.yaml"));
        this.flows.all().stream().filter(flow -> Set.of("demo", "open-data").contains(flow.workspace())).map(SavedFlow::yaml).forEach(yamls::add);

        assertEquals(9 + 6 + 15, yamls.size());
        for (var yaml : yamls)
            request().body(Map.of("yaml", yaml)).post("/api/check?workspace={id}", other).then().statusCode(200)
                /* The other flows of its workspace aren't there */
                .body("payload.problems.message", everyItem(startsWith("there is no type flows.")));
    }

    /* Twice, since the second run finds what the first one left */
    @Test
    void theSamplesOfTheShopRun() throws Exception
    {
        this.leadHere();
        /* A blueprint may have set the prices already */
        this.outcomeIn(this.likeTheDemo(), "steps: { all: { type: flow.text, config: { text: all } }, none: { type: jdbc.write-each, in: all, config: { sql: update products set price = 1000 } } }");
        var first = this.runTheShop();
        var again = this.runTheShop();

        for (var results : List.of(first, again))
        {
            assertEquals("sales-2026-12-25.csv", results.get("night-run").at("/report/value/key").asString());
            assertEquals(120, results.get("load-orders").at("/aside/seen").asInt() + results.get("load-orders").at("/loaded/value").asInt());
            assertEquals("sales-2026-12-26.csv", results.get("sales-report").at("/report/value/key").asString());
            /* The price that the partner gives, which an earlier flow wrote */
            assertEquals("1050", results.get("take-order").at("/order/value/0/amount").toString());
        }
        assertTrue(first.get("refresh-prices").at("/changes/seen").asInt() >= 10, first.toString());
        assertEquals(6, first.get("sales-report").at("/customers/value").valueStream().map(total -> total.path("customer").asString()).distinct().count());

        /* All of them show on the page */
        request().get("/demo/now").then().statusCode(200)
            .body(containsString("reports/sales-2026-12-26.csv"), containsString("reports/wrong-orders-2026-12-25.csv"), containsString("<s>10.00</s>"), containsString("<b>ada</b>"), not(containsString("refresh the prices")))
        ;
    }

    /* With seconds for minutes */
    @Test
    void theLiveOrdersAreSavedAsTheyCome()
    {
        this.leadHere();
        var orders = this.demo("live-orders");
        this.save(orders, orders.version(), orders.yaml().replace("PT10S", "PT1S").replace("PT1M", "PT2S").replace("late: PT1S", "late: PT0S"));
        this.schedule(orders, ALWAYS, Map.of(), true).statusCode(200);

        this.await(() -> request().get("/demo/now").then().statusCode(200).extract().asString().contains("/demo/store/lake/live-orders/"));
        var run = this.runs(orders, State.RUNNING).getFirst();
        var samples = this.scheduler.outcome(run.id()).orElseThrow().samples();
        assertTrue(samples.get("latest orders").seen() >= 2);
        assertTrue(samples.get("chart").seen() >= 1);
        request().delete("/api/flows/{id}/schedule", orders.id()).then().statusCode(204);
        this.awaitState(run.id(), State.STOPPED);
    }

    /* They all have the same id here: the table takes the first one at most */
    @Test
    void anOrderThatTheDatabaseRefusesDoesNotStopTheLiveOnes()
    {
        var yaml = here(this.demo("live-orders").yaml()).replace("values (:id,", "values ('the same',");
        var orders = this.flows.create(this.likeTheDemo(), "flow " + UUID.randomUUID(), yaml);
        this.schedule(orders, ALWAYS, Map.of(), true).statusCode(200);

        this.await(() -> !this.runs(orders, State.RUNNING).isEmpty());
        var run = this.runs(orders, State.RUNNING).getFirst();
        this.await(() -> this.scheduler.outcome(run.id()).map(outcome -> outcome.samples().get("refused orders")).filter(refused -> refused.seen() >= 2).isPresent());
        assertEquals(State.RUNNING, this.state(run.id()));
        request().delete("/api/flows/{id}/schedule", orders.id()).then().statusCode(204);
        this.awaitState(run.id(), State.STOPPED);
    }

    /* What the store of the demo understands, asked by the client of S3 */
    @Test
    void theStoreOfTheDemoTakesWhatTheStepsSend() throws Exception
    {
        var results = this.outcomeIn(this.likeTheDemo(), """
            steps:
              words: { type: flow.input-list, config: { key: words, default: [one, two] } }
              bytes: { type: commons.json-lines, in: words }
              at:    { type: s3.at, config: { bucket: tests, key: "a b/é&<1>.txt" } }
              put:   { type: s3.write, connection: store, in: [bytes, at] }
              again: { type: s3.write, connection: store, in: [bytes, put], config: { ifAbsent: true } }
              moved: { type: s3.move, connection: store, in: again, config: { bucket: tests, prefix: "moved " } }
              read:  { type: s3.read, connection: store, in: moved }
              lines: { type: commons.lines, in: read }
              found: { type: flow.collect-all, in: lines, config: { name: lines } }
            """).path("results");
        assertEquals("[\"\\\"one\\\"\",\"\\\"two\\\"\"]", results.at("/lines/value").toString());
        given().get("/demo/store/tests").then().statusCode(200).body(containsString("<Key>moved a b/é&amp;&lt;1&gt;.txt</Key>"), not(containsString("<Key>a b")));
        given().body(new byte[1024 * 1024 + 1]).contentType("application/octet-stream").put("/demo/store/tests/large").then().statusCode(400);
        given().body("<script>").contentType("text/html").put("/demo/store/tests/page.html").then().statusCode(200);
        given().get("/demo/store/tests/page.html").then().statusCode(200).header("Content-Disposition", "attachment").contentType("application/octet-stream");
        given().get("/demo/store/tests/none").then().statusCode(404).body(containsString("NoSuchKey"));
        for (int i = 0; i < 201; i++)
            given().body("a").contentType("text/plain").put("/demo/store/tests/many-" + i).then().statusCode(200);
        given().get("/demo/store/tests/page.html").then().statusCode(404);
        given().get("/demo/store/orders?prefix=2026-12-25/").then().statusCode(200).body(containsString("shop1_2026-12-25.jsonl.gz"));
    }

    /* What the first page offers has to run as it is */
    @Test
    void theBlueprintsRun() throws Exception
    {
        List<Map<String, String>> blueprints = request().get("/api/blueprints").then().statusCode(200).extract().path("payload");
        var results = new TreeMap<String, JsonNode>();
        for (var blueprint : blueprints)
            results.put(blueprint.get("name"), this.outcomeOfText(blueprint.get("yaml")).path("results"));

        assertEquals(9, results.size());
        assertEquals("[40,40,40]", results.get("files-to-database").at("/rows per file/value").toString());
        assertEquals("[10,10,5]", results.get("api-to-database").at("/rows per page/value").toString());
        assertEquals("visits/2026-12-26T08:00:00Z.jsonl.gz", results.get("topic-to-lake").at("/written/value/0/key").asString());
        var refused = this.outcomeOfText("""
            steps:
              records: { type: kafka.available, config: { topic: visits-refused, group: tests, timed: false } }
              refused: { type: commons.from-json, in: records }
              result: { type: flow.collect-all, in: refused, config: { name: refused } }
            """).at("/results/refused/value");
        assertEquals(1, refused.size());
        assertEquals("{\"customer\":\"bob\",\"page\":\"/products/SKU-1", refused.path(0).path("value").asString());
        assertTrue(refused.path(0).path("error").asString().contains("Unexpected end-of-input"), refused.toString());
        assertEquals("products.jsonl.gz", results.get("database-export").at("/written/value/key").asString());
        assertEquals(91, results.get("report-from-files").at("/customers/value").valueStream().mapToInt(customer -> customer.path("sales").asInt()).sum());
        assertEquals(14, results.get("tell-a-channel").at("/messages/seen").asInt());
        int listed = results.get("database-to-api").at("/listed/seen").asInt();
        assertTrue(listed >= 10, "listed: " + listed);
        /* What they sent is on the page of the demo, for whoever looks */
        request().get("/demo/now").then().statusCode(200).body(containsString("The price of Hammer is now"), containsString("<b>Wrench</b>"));
        assertEquals(30, results.get("enrich-from-api").at("/sales/seen").asInt());
        assertTrue(results.get("enrich-from-api").at("/sales/value").valueStream().allMatch(sale -> sale.path("price").isNumber()));
        assertEquals(25, results.get("site-to-table").at("/products/seen").asInt());
        for (var apart : Map.of("enrich-from-api", "unknown", "database-to-api", "refused", "tell-a-channel", "refused", "files-to-database", "not loaded").entrySet())
            assertEquals(0, results.get(apart.getKey()).path(apart.getValue()).path("seen").asInt(-1), apart.toString());
    }

    @Test
    void whatAnApiRefusesIsListedApart() throws Exception
    {
        /* A run can only take a few seconds here */
        var enrich = this.blueprint("enrich-from-api").replace("busy/products/{sku}", "products/{customer}").replace("PT0.2S", "PT0.01S");
        var unknown = this.outcomeOfText(enrich).path("results");
        assertEquals(List.of(0, 30), List.of(unknown.at("/sales/seen").asInt(-1), unknown.at("/unknown/seen").asInt()));
        assertTrue(unknown.at("/unknown/value/0/error").asString().contains("returned 404"), unknown.toString());
        assertTrue(unknown.at("/unknown/value/0/value").has("sku"), unknown.toString());

        var send = this.blueprint("database-to-api").replace("PT0.5S", "PT0.01S");
        var refused = this.outcomeOfText(send.replace("listings/{sku}", "listings/{name}")).path("results");
        assertTrue(refused.at("/refused/seen").asInt() >= 10, refused.toString());

        /* A chat wants a text */
        var tell = this.blueprint("tell-a-channel").replace("|| name ||", "|| nullif(name, 'Hammer') ||");
        var told = this.outcomeOfText(tell).path("results");
        assertEquals(List.of(12, 2), List.of(told.at("/messages/seen").asInt(-1), told.at("/refused/seen").asInt(-1)), told.toString());
        assertTrue(told.at("/refused/value/0/error").asString().contains("returned 400"), told.toString());

        /* One that it refuses, and one that it answers without any figure */
        var power = this.flows.named("power-by-day").orElseThrow().yaml()
            .replaceAll("base: \"[^\"]+\"", "base: \"http://localhost:8190/partner/\"").replace("json?where=date%3D%27{}%27", "products?page={}").replace("in: answer\n", "in: answer\n    config: { at: items }\n")
            .replaceAll("default: \\[.+?]", "default: [none, \"99\"]").replace("PT1S", "PT0.01S");
        var days = this.outcomeIn(this.likeTheDemo(), power).path("results");
        var missing = days.at("/missing/value").valueStream().collect(Collectors.toMap(day -> day.path("day").asString(), day -> day.at("/why/error").asString()));
        assertEquals(Set.of("none", "99"), missing.keySet());
        assertTrue(missing.get("none").contains("returned 404") && missing.get("99").contains("is not present"), missing.toString());
        assertEquals(0, days.at("/written/seen").asInt(-1), days.toString());

        /* Nobody answers: it isn't about a product */
        var down = this.activations.detail(this.runToItsEnd(Workspace.DEFAULT, send.replace("http://localhost:8190/partner/", "http://127.0.0.1:1/"))).orElseThrow();
        assertEquals(State.FAILED, down.activation().state());
    }

    @Test
    void aFileThatIsNotCompressedDoesNotStopTheOthers() throws Exception
    {
        given().body(new byte[0]).contentType("application/octet-stream").put("/demo/store/orders/2026-12-25_SUCCESS").then().statusCode(200);
        given().body("id,customer").contentType("text/csv").put("/demo/store/orders/2026-12-25.csv").then().statusCode(200);
        var results = this.outcomeIn(this.likeTheDemo(), this.blueprint("files-to-database").replace("key: 2026-12-25/", "key: 2026-12-25")).path("results");

        assertEquals(List.of(0, 0, 40, 40, 40), results.at("/rows per file/value").valueStream().map(JsonNode::asInt).sorted().toList());
        assertEquals(List.of("2026-12-25.csv", "2026-12-25_SUCCESS"), results.at("/not loaded/value").valueStream().map(JsonNode::asString).sorted().toList());
    }

    private String blueprint(String name)
    {
        List<Map<String, String>> all = request().get("/api/blueprints").then().statusCode(200).extract().path("payload");
        return all.stream().filter(one -> one.get("name").equals(name)).findFirst().orElseThrow().get("yaml");
    }

    /* On the database and the files that are in memory. The others need a broker or a folder */
    @Test
    void theBlueprintsRunInTheDemoToo() throws Exception
    {
        var demo = this.likeTheDemo();
        List<Map<String, String>> blueprints = request().get("/api/blueprints").then().statusCode(200).extract().path("payload");
        for (var blueprint : blueprints)
            if (!Set.of("topic-to-lake", "report-from-files").contains(blueprint.get("name")))
                this.outcomeIn(demo, blueprint.get("yaml"));
    }

    /* Anyone can write there. Another site can't, not even through the browser of someone who has the playground open */
    @Test
    void theDemoTakesShortMessagesAndShowsThemAsText()
    {
        given().contentType("application/json").body(Map.of("text", "<img src=x onerror=alert(1)>")).post("/demo/chat/tests").then().statusCode(200);
        request().get("/demo/now").then().body(containsString("&lt;img src=x onerror=alert(1)&gt;"), not(containsString("<img")));
        given().contentType("application/json").body(Map.of("text", "x".repeat(2_001))).post("/demo/chat/tests").then().statusCode(400);
        given().contentType("application/json").body(Map.of("customer", "ada")).post("/demo/chat/tests").then().statusCode(400).body(startsWith("a message needs a field named text"));
        given().header("Origin", "https://elsewhere.example").contentType("text/plain").body("{\"text\": \"Hello\"}").post("/demo/chat/tests").then().statusCode(403);
        given().contentType("application/json").body(Map.of("price", 100)).put("/partner/listings/SKU-9999").then().statusCode(404);

        for (int i = 0; i < 101; i++)
            given().contentType("application/json").body(Map.of("text", "one of many")).post("/demo/chat/tests").then().statusCode(200);
        request().get("/demo/now").then().body(not(containsString("&lt;img")));
    }

    @Test
    void thePageOfTheDemoLeadsToEachOfItsFlows()
    {
        var page = request().get("/demo/").then().statusCode(200).extract().asString();
        for (var flow : this.flows.all().stream().filter(flow -> flow.workspace().equals("demo")).toList())
            assertTrue(page.contains("/flows/" + flow.id()), flow.name().toString());
        assertTrue(page.contains("<code>SKU-100</code> Hammer<") && page.contains("<code>SKU-124</code>"), page);
        for (var tool : List.of("Hammer", "Saw", "Drill", "Lamp", "Rake", "Shovel", "Ladder", "Bucket", "Brush", "Wrench"))
            assertTrue(page.contains("<symbol id=\"" + tool + "\"") && page.contains("<use href=\"#" + tool + "\"/>"), tool);
        for (var unfilled : List.of("\"flow:", "{now}"))
            assertFalse(page.contains(unfilled), unfilled);
    }

    /** What the workspace of the demo starts with, in the order of {@link #SHOP}. */
    private List<SavedFlow> shop()
    {
        return SHOP.stream().map(this::demo).toList();
    }

    private SavedFlow demo(String name)
    {
        return this.flows.named(name).filter(flow -> flow.workspace().equals("demo")).orElseThrow();
    }

    private Map<String, JsonNode> runTheShop()
    {
        var results = new TreeMap<String, JsonNode>();
        for (var flow : this.shop())
            results.put(flow.name().orElseThrow(), this.outcomeWith(flow, flow.yaml(), Map.of()).path("results"));
        return results;
    }

    /** The flows and the connections of the demo name the port that the playground usually has. */
    private void leadHere()
    {
        var demo = this.workspaces.get("demo");
        this.workspaces.save(demo.id(), demo.version(), demo.name(), demo.description(), demo.badge(), here(demo.yaml()));
        for (var flow : this.flows.all().stream().filter(flow -> flow.workspace().equals("demo")).toList())
            assertTrue(this.flows.save(flow.id(), flow.version(), here(flow.yaml())).isPresent());
    }

    /** Another workspace on the same database and files: that of the demo keeps the flows that it came with. */
    private String likeTheDemo()
    {
        return this.workspace(here(this.workspaces.get("demo").yaml()));
    }

    private static String here(String yaml)
    {
        return yaml.replace("localhost:8190", address().getAuthority());
    }

    private JsonNode outcomeOfText(String text) throws Exception
    {
        return this.outcomeIn(Workspace.DEFAULT, text);
    }

    private JsonNode outcomeIn(String workspace, String text) throws Exception
    {
        var run = this.runToItsEnd(workspace, text);
        var outcome = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow();
        assertEquals(State.SUCCEEDED, this.state(run), outcome.toString());
        return outcome;
    }

    private String runToItsEnd(String workspace, String text) throws Exception
    {
        var yaml = here(text);
        request().body(Map.of("yaml", yaml)).post("/api/check?workspace={id}", workspace).then().statusCode(200).body("payload.problems", equalTo(List.of()));
        var run = this.run(this.flows.create(workspace, "flow " + UUID.randomUUID(), yaml), yaml, Map.of());
        this.await(() -> this.state(run).isOver());
        return run;
    }
}
