package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The flows that the playground comes with: blueprints, and the workspaces of the demo. */
abstract class SampleTests extends RunningPlayground
{
    /* Each after those whose results it reads */
    private static final List<String> SHOP = List.of("archive-web-orders", "night-run", "load-orders", "orders-of-the-day", "refresh-prices", "export-products", "sales-report", "price-watch", "write-report", "send-events", "load-if-clean", "invoices", "careful-shipping");

    /* They read open data: only what the check tells is known without a network */
    @Test
    void theSamplesHaveNoProblem()
    {
        for (var workspace : Map.of("demo", 15, "open-data", 14).entrySet())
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

        assertEquals(9 + 15 + 14, yamls.size());
        for (var yaml : yamls)
            request().body(Map.of("yaml", yaml)).post("/api/check?workspace={id}", other).then().statusCode(200)
                /* The other flows of its workspace aren't there */
                .body("payload.problems.message", everyItem(startsWith("there is no type flows.")));
    }

    /* Twice, since the second run finds what the first one left */
    @Test
    void theSamplesOfTheShopRun() throws Exception
    {
        for (var flow : this.shop())
            assertTrue(this.flows.save(flow.id(), flow.version(), flow.yaml().replace("localhost:8190", address().getAuthority())).isPresent());
        /* The totals are those of the table, where a blueprint puts orders that aren't right too */
        this.outcomeOfText("steps: { all: { type: flow.text, config: { text: all } }, none: { type: jdbc.write-each, in: all, config: { sql: delete from orders } } }");

        var first = this.runTheShop();
        var again = this.runTheShop();

        for (var night : List.of(first.get("night-run"), again.get("night-run")))
            assertEquals("{\"day\":\"2026-12-25\",\"products\":25}", night.at("/summary/value/export").toString());
        assertEquals(3, first.get("archive-web-orders").at("/archived/seen").asInt());
        assertEquals("2026-12-26T08", first.get("archive-web-orders").at("/by-hour/value/0/hour").asString());
        for (var loaded : List.of(first.get("load-orders"), again.get("load-orders")))
            assertEquals(120, loaded.at("/aside/seen").asInt() + loaded.at("/totals/value").valueStream().mapToInt(currency -> currency.path("orders").asInt()).sum());
        assertEquals(120, first.get("orders-of-the-day").at("/right/seen").asInt() + first.get("orders-of-the-day").at("/wrong/seen").asInt());

        var invoices = first.get("invoices");
        assertEquals(60, invoices.at("/invoices/seen").asInt() + invoices.at("/refused/seen").asInt());
        assertEquals(invoices.at("/invoices/seen").asInt(), invoices.at("/customers/value").valueStream().mapToInt(customer -> customer.path("orders").asInt()).sum());

        assertEquals("SKU-999", first.get("sales-report").at("/unknown/value/0/sku").asString());
        assertEquals(90, first.get("sales-report").at("/customers/value").valueStream().mapToInt(customer -> customer.path("sales").asInt()).sum());
        /* Once the prices are those of the API, the site still has its own */
        assertEquals(10, again.get("price-watch").at("/differences/seen").asInt());
        assertTrue(again.get("price-watch").at("/differences/value").valueStream().allMatch(product -> product.path("difference").asDouble() != 0));

        /* What was sent, archived or copied isn't again */
        assertEquals("[0,0]", List.of(again.get("send-events").at("/sent/value"), again.get("send-events").at("/waiting/value/0/events")).toString().replace(" ", ""));
        assertEquals(0, again.get("archive-web-orders").at("/archived/seen").asInt());
        /* 5 of the 120 are wrong: with the limit of 10%, all the others are loaded */
        var clean = first.get("load-if-clean");
        assertEquals(clean.at("/verdict/value/0/valid").asInt(), clean.at("/loaded/value").asInt());
        assertEquals(120, clean.at("/loaded/value").asInt() + clean.at("/invalid/seen").asInt());
        var ifClean = this.shop().stream().filter(flow -> flow.name().equals(Optional.of("load-if-clean"))).findFirst().orElseThrow();
        var stopped = this.outcomeWith(ifClean, ifClean.yaml().replace("default: 10,", "default: 1,"), Map.of()).path("results");
        assertEquals("0", stopped.at("/loaded/value").toString());
        assertTrue(stopped.at("/verdict/value/0/stopped").asBoolean(), stopped.toString());
    }

    /* With seconds for minutes. Nothing comes after the last order, and its file is written all the same */
    @Test
    void theLiveOrdersAreArchivedAsTheyCome() throws Exception
    {
        var orders = this.demo("live-orders");
        this.outcomeWith(orders, orders.yaml().replace("PT1S", "PT0.1S").replace("100000", "12"), Map.of());
        var archive = this.demo("live-orders-to-s3");
        this.save(archive, 1, archive.yaml().replace("PT1M", "PT1S").replace("PT5S", "PT0S"));
        this.schedule(archive, ALWAYS, Map.of(), true).statusCode(200);

        var archived = """
            steps:
              at:    { type: s3.at, config: { bucket: lake, key: live-orders/ } }
              files: { type: s3.open, connection: store, in: at }
              texts: { type: commons.gunzip, in: files.content }
              lines: { type: commons.lines, in: texts }
              found: { type: flow.count, in: lines }
              kept:  { type: flow.collect-all, in: found, config: { name: orders } }
            """;
        this.await(() -> this.outcomeOfText(archived).at("/results/orders/value").valueStream().mapToInt(JsonNode::asInt).sum() == 12);
        var run = this.runs(archive, State.RUNNING).getFirst();
        assertEquals(12, this.scheduler.outcome(run.id()).orElseThrow().samples().get("latest orders").seen());
        request().delete("/api/flows/{id}/schedule", archive.id()).then().statusCode(204);
        this.awaitState(run.id(), State.STOPPED);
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
        assertEquals("products.jsonl.gz", results.get("database-export").at("/written/value/key").asString());
        assertEquals(91, results.get("report-from-files").at("/customers/value").valueStream().mapToInt(customer -> customer.path("sales").asInt()).sum());
        assertEquals(3, results.get("store-to-store").at("/copied/seen").asInt());
        /* What was copied isn't again */
        var again = blueprints.stream().filter(blueprint -> blueprint.get("name").equals("store-to-store")).findFirst().orElseThrow();
        assertEquals(0, this.outcomeOfText(again.get("yaml")).at("/results/copied/seen").asInt());
        assertEquals("24", results.get("rows-to-topic").at("/sent/value").toString());
        assertEquals(30, results.get("enrich-from-api").at("/sales/seen").asInt());
        assertTrue(results.get("enrich-from-api").at("/sales/value").valueStream().allMatch(sale -> sale.path("price").isNumber()));
        assertEquals(25, results.get("site-to-table").at("/products/seen").asInt());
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

    private JsonNode outcomeOfText(String text) throws Exception
    {
        var yaml = text.replace("localhost:8190", address().getAuthority());
        this.check(yaml).body("payload.problems", equalTo(List.of()));
        var run = this.run(this.flow(yaml), yaml, Map.of());
        this.await(() -> this.state(run).isOver());
        var outcome = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow();
        assertEquals(State.SUCCEEDED, this.state(run), outcome.toString());
        return outcome;
    }
}
