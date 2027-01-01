package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.activation.value.ValueStore;
import com.noleme.flow.playground.engine.measure.Measures;
import com.noleme.flow.playground.engine.measure.Measures.Progress;
import com.noleme.flow.playground.engine.measure.Metrics;
import com.noleme.flow.playground.engine.measure.store.MeasureStore;
import io.quarkus.test.junit.QuarkusMock;
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a run tells while it goes on, and what is kept of it. A run can take three seconds here. */
abstract class RunTests extends RunningPlayground
{
    private final MeasureStore measures = bean(MeasureStore.class);
    private final ValueStore values = bean(ValueStore.class);

    private static final String LONG = """
        steps:
          letter: { type: flow.input-text, config: { key: letter } }
          kept:   { type: flow.collect, in: letter, config: { name: letter } }
        """;

    @Test
    void runsAFlowAndTellsWhatHappened() throws Exception
    {
        var run = this.run(this.flow(TOTALS), TOTALS, Map.of("orders", "50"));
        var told = this.follow(run, 0);
        assertTrue(told.contains("is rejected: no "), told);
        assertTrue(told.contains("\"state\":\"SUCCEEDED\""), told);

        var detail = this.activations.detail(run).orElseThrow();
        assertEquals(State.SUCCEEDED, detail.activation().state());
        assertEquals(TOTALS, detail.yaml());
        var outcome = detail.outcome().orElseThrow();
        assertEquals(0, outcome.path("problems").size());
        assertEquals(2, outcome.path("samples").path("rejected").path("value").size());
        int rejected = outcome.path("samples").path("rejected").path("seen").asInt();
        int valid = 0;
        for (JsonNode total : outcome.path("results").path("totals").path("value"))
            valid += total.path("orders").asInt();
        assertEquals(50, valid + rejected);
    }

    /* A browser that lost its connection sends the id of the last event it had */
    @Test
    void whatWasToldIsNotToldAgain() throws Exception
    {
        var run = this.run(this.flow(TOTALS), TOTALS, Map.of("orders", "50"));
        this.follow(run, 0);
        var news = this.activations.newsAfter(run, 0);
        var again = this.follow(run, news.getLast().seq());
        assertFalse(again.contains("event:news"), again);
        assertTrue(again.contains("event:state"), again);
    }

    @Test
    void aFailureNamesItsStep()
    {
        var run = this.run(this.flow(TOTALS), TOTALS, Map.of("orders", "200000"));
        this.awaitState(run, State.FAILED);
        var problem = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow().path("problems").path(0);
        assertEquals("orders", problem.path("step").asString());
        assertTrue(problem.path("message").asString().contains("not 200000"), problem.toString());
    }

    /* Each order is counted, whatever the log keeps */
    @Test
    void tellsHowLongEachStepTook() throws Exception
    {
        var flow = this.flow(TOTALS);
        var run = this.run(flow, TOTALS, Map.of("orders", "500"));
        var told = this.follow(run, 0);
        var kept = this.measures.find(run).orElseThrow();
        assertTrue(told.contains(Formats.JSON.writeValueAsString(kept.progress())), told);
        assertEquals(500, kept.progress().given().get("orders").get("value"));
        var orders = kept.progress().timings().get("orders");
        assertTrue(orders.from() < kept.progress().timings().get("totals").from(), kept.toString());
        assertTrue(orders.slowest() <= orders.busy(), kept.toString());

        var checked = "metrics.steps.find { it.step == 'checked' && it.node == 'check orders/check amount and currency' }.took";
        request().get("/api/activations/{id}/measures", run).then().statusCode(200)
            .body("payload.metrics.runs[0].error", equalTo("none")).body("payload.metrics.runs[0].took.count", equalTo(1))
            .body("payload.metrics.steps.find { it.step == 'totals' }.took.count", equalTo(1))
            .body("payload." + checked + ".count", equalTo(500)).body("payload." + checked + ".p95", greaterThan(0f));
        this.follow(this.run(flow, TOTALS, Map.of("orders", "100")), 0);
        request().get("/api/flows/{id}/metrics", flow.id()).then().statusCode(200).body("payload.activations", equalTo(2)).body("payload.metrics.runs[0].took.count", equalTo(2)).body("payload." + checked + ".count", equalTo(600));
        request().get("/api/flows/{id}/metrics", this.flow(TOTALS).id()).then().statusCode(200).body("payload.activations", equalTo(0)).body("payload.since", equalTo(null));
        request().get("/api/flows/{id}/metrics", "nope").then().statusCode(404);
        request().get("/api/activations/{id}/measures", "nope").then().statusCode(404);
    }

    @Test
    void oldMeasuresAreForgotten()
    {
        var flow = this.flow(TOTALS);
        var now = Instant.now();
        var metrics = Metrics.sum(List.of());
        var old = new Measures(UUID.randomUUID().toString(), flow.id(), now.minus(Duration.ofDays(400)), Progress.NONE, metrics);
        var recent = new Measures(UUID.randomUUID().toString(), flow.id(), now, Progress.NONE, metrics);
        for (var one : List.of(old, recent, recent))
            this.measures.keep(one);
        /* A run that is still in the history keeps its own, however many come after it */
        var run = this.run(flow, TOTALS, Map.of("orders", "1"));
        this.awaitState(run, State.SUCCEEDED);
        for (int i = 1; i <= 5; i++)
            this.measures.keep(new Measures("call " + i + " of " + flow.id(), flow.id(), now.plusSeconds(60 + i), Progress.NONE, metrics));
        this.measures.forget(now.minus(Duration.ofDays(500)), 3);
        assertEquals(List.of("call 5 of " + flow.id(), "call 4 of " + flow.id(), "call 3 of " + flow.id(), run), this.measures.latest(flow.id(), 10).stream().map(Measures::activation).toList());
        this.measures.keep(old);
        this.measures.keep(recent);
        assertTrue(this.measures.find(old.activation()).isPresent());

        this.measures.forget(now.minus(Duration.ofDays(300)), 200);
        assertEquals(Optional.empty(), this.measures.find(old.activation()));
        assertTrue(this.measures.find(recent.activation()).isPresent());
        assertTrue(this.flows.delete(flow.id()));
        assertEquals(List.of(), this.measures.latest(flow.id(), 10));
    }

    @Test
    void aLargeValueLosesItsEnd()
    {
        var flow = this.flow(LONG);
        var outcome = this.outcomeWith(flow, LONG, Map.of("letter", "a".repeat(1_500_000)));
        var kept = outcome.path("results").path("letter");
        assertTrue(kept.path("cut").asBoolean());
        assertEquals("kept", kept.path("step").asString());
        assertEquals(1_000_000, kept.path("value").asString().getBytes(StandardCharsets.UTF_8).length + 2);
        assertTrue(this.outcomeWith(flow, LONG, Map.of("letter", "short")).path("results").path("letter").path("cut").isMissingNode());
    }

    /* Another place says how much it takes, and is told what to forget: the runs that aren't kept (3 of each flow are), then the others */
    @Test
    void whatIsKeptCanBeElsewhere()
    {
        var elsewhere = new Elsewhere();
        QuarkusMock.installMockForType(elsewhere, ValueStore.class);
        var letter = "a".repeat(1_500_000);
        var flow = this.flow(LONG);
        var outcome = this.outcomeWith(flow, LONG, Map.of("letter", letter));
        assertEquals(letter, outcome.path("results").path("letter").path("value").asString());
        assertTrue(outcome.path("results").path("letter").path("cut").isMissingNode());

        var first = this.activations.latest(Filter.of(flow.id()), FIRST).items().getFirst().id();
        assertEquals(Set.of(first), elsewhere.kept.keySet());
        for (int i = 0; i < 3; i++)
            this.outcomeWith(flow, LONG, Map.of("letter", "b"));
        this.await(() -> !elsewhere.kept.containsKey(first));
        assertEquals(3, elsewhere.kept.size());
        assertTrue(this.flows.delete(flow.id()));
        assertEquals(Map.of(), elsewhere.kept);
    }

    @Test
    void whatWasKeptGoesWithItsRun()
    {
        var flow = this.flow(LONG);
        this.outcomeWith(flow, LONG, Map.of("letter", "b"));
        var run = this.activations.latest(Filter.of(flow.id()), FIRST).items().getFirst().id();
        assertEquals("[\"b\"]", this.values.find(run).values().toString());
        assertTrue(this.flows.delete(flow.id()));
        assertEquals(Map.of(), this.values.find(run));
    }

    /* A courier that doesn't go to everyone */
    @Test
    void goesOnWithoutWhatFailed() throws Exception
    {
        var yaml = new String(RunTests.class.getResourceAsStream("/careful-shipping.yml").readAllBytes(), StandardCharsets.UTF_8);
        this.check(yaml).body("payload.problems.size()", equalTo(0));
        var run = this.run(this.flow(yaml), yaml, Map.of("orders", "2000"));
        this.awaitState(run, State.SUCCEEDED);

        var outcome = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow();
        var failed = outcome.path("failures").path("by-courier");
        assertTrue(failed.path("seen").asInt() > 20, failed.toString());
        assertEquals(20, failed.path("value").size());
        assertEquals("farid", failed.path("value").path(0).path("value").path("customer").asString());
        assertTrue(failed.path("value").path(0).path("error").asString().contains("No courier goes to farid"));

        assertEquals(2000, outcome.path("results").path("answers").path("seen").asInt());
        /* Each order goes one way, or fails: nothing is counted twice, nor lost */
        var given = this.measures.find(run).orElseThrow().progress().given();
        assertEquals(2000, given.get("large").get("value") + given.get("small").get("value"));
        var refused = given.get("by-courier").get("dear");
        assertTrue(refused > 20, given.toString());
        assertEquals(refused, given.get("by-post-instead").get("value"));
        assertEquals(given.get("large").get("value"), given.get("by-courier").get("value") + refused + failed.path("seen").asInt());
        assertEquals(2000 - failed.path("seen").asInt(), given.get("shipped").get("value"));
        assertEquals(2000, given.get("answer").get("value"));
    }

    @Test
    void aChartIsToldFromWhatLooksLikeOne() throws Exception
    {
        var yaml = TOTALS + """
              table: { type: dflib.table, in: totals }
              bars:  { type: chart.bar, in: table, config: { x: customer, y: [amount], tooltip: "{orders} orders" } }
              drawn: { type: flow.collect, in: bars, config: { name: chart } }
              seen:  { type: flow.sample, in: bars, config: { name: charts, last: 2 } }
            """;
        this.check(yaml).body("payload.problems", equalTo(List.of()));
        var run = this.run(this.flow(yaml), yaml, Map.of("orders", "40"));
        this.awaitState(run, State.SUCCEEDED);
        var outcome = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow();

        assertTrue(outcome.at("/results/chart/charts").asBoolean());
        assertEquals("bars", outcome.at("/results/chart/value/type").asString());
        assertEquals(outcome.at("/results/totals/value").size(), outcome.at("/results/chart/value/rows/shown").size());
        assertEquals(Set.of("customer", "amount", "orders"), Set.copyOf(outcome.at("/results/chart/value/rows/shown/0").propertyNames()));
        assertTrue(outcome.at("/samples/charts/charts").asBoolean());
        assertEquals(outcome.at("/results/chart/value"), outcome.at("/samples/charts/value/0"));
        assertTrue(outcome.at("/results/totals/charts").isMissingNode());
        request().get("/api/map").then().statusCode(200).body("payload.tiles", startsWith("https://")).body("payload.credit", containsString("openstreetmap.org/copyright"));
    }

    /* Nobody listens there, and a failure doesn't tell the token */
    @Test
    void aConnectionThatFailsIsTold() throws Exception
    {
        var yaml = """
            connections:
              gone: { type: http, config: { base: "http://127.0.0.1:1/", token: { secret: LOCAL_PASSWORD } } }
            steps:
              page: { type: http.get, config: { path: rates } }
              text: { type: commons.gunzip, in: page }
            """;
        this.check(yaml).body("payload.problems", equalTo(List.of()));
        var run = this.run(this.flow(yaml), yaml, Map.of());
        this.awaitState(run, State.FAILED);
        var problem = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow().path("problems").path(0);
        assertEquals("page", problem.path("step").asString());
        assertTrue(problem.path("message").asString().contains("ConnectException"), problem.toString());

        /* A pool only tells that it can't connect: the reason is behind */
        var query = "steps: { rows: { type: jdbc.query, connection: gone, config: { sql: select 1 } } }\nconnections: { gone: { type: jdbc, config: { url: 'jdbc:postgresql://127.0.0.1:1/shop' } } }";
        run = this.run(this.flow(query), query, Map.of());
        this.awaitState(run, State.FAILED);
        problem = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow().path("problems").path(0);
        assertTrue(problem.path("message").asString().contains("127.0.0.1:1 refused"), problem.toString());
    }

    /* What it did is there: the values are those of a run that went to its end */
    @Test
    void aConnectionThatCannotBeClosedLeavesTheResults() throws Exception
    {
        var yaml = """
            connections:
              front: { type: com.acme.doors, config: { sticks: true } }
            steps:
              knock: { type: com.acme.doors.knock }
              kept:  { type: flow.collect, in: knock, config: { name: who } }
            """;
        this.check(yaml).body("payload.problems", equalTo(List.of()));
        var run = this.run(this.flow(yaml), yaml, Map.of());
        this.awaitState(run, State.FAILED);
        var outcome = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow();
        assertEquals("nobody", outcome.at("/results/who/value").asString());
        assertTrue(outcome.at("/problems/0/message").asString().contains("the connection front can't be closed: it sticks"), outcome.toString());
    }

    /* JSON that is nested too deep to be written, as anything that fails while a run is followed: it has to have an end */
    @Test
    void aRunWhoseResultsCannotBeWrittenHasFailed() throws Exception
    {
        var yaml = "steps: { maze: { type: com.acme.doors.maze }, kept: { type: flow.collect, in: maze, config: { name: maze } } }";
        var run = this.run(this.flow(yaml), yaml, Map.of());
        this.awaitState(run, State.FAILED);
        assertTrue(this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow().at("/problems/0/message").asString().startsWith("What it did can't be written"));
        assertFalse(this.scheduler.askToStop(run));
    }

    /* It gives ten orders a second */
    @Test
    void theLatestSamplesAreThereWhileItRuns() throws Exception
    {
        var run = this.run(this.flow(SLOW), SLOW, Map.of("orders", "12"));
        var seen = new ArrayList<JsonNode>();
        this.await(() -> {
            /* Asked first: the last samples are those of a run that is over */
            boolean isOver = this.state(run).isOver();
            var outcome = request().get("/api/activations/{id}", run).then().statusCode(200).extract().asString();
            var sample = Formats.JSON.readTree(outcome).at("/payload/outcome/samples/seen");
            if (!sample.isMissingNode() && (seen.isEmpty() || !seen.getLast().equals(sample)))
                seen.add(sample);
            return isOver;
        });
        assertTrue(seen.size() >= 2, seen.toString());
        assertEquals(12, seen.getLast().path("seen").asInt());
        assertEquals(seen.size(), seen.stream().map(sample -> sample.at("/value/0")).distinct().count());

        var going = this.run(this.flow(SLOW), SLOW, Map.of("orders", "15"));
        var told = this.follow(going, 0);
        assertTrue(told.contains("event:outcome"), told);
        assertTrue(told.lastIndexOf("event:outcome") < told.lastIndexOf("event:state"), told);
    }

    @Test
    void aRunThatLastsTooLongIsStopped()
    {
        var run = this.run(this.flow(SLOW), SLOW, Map.of());
        this.awaitState(run, State.FAILED);
        var detail = this.activations.detail(run).orElseThrow();
        assertEquals(Map.of("orders", "600"), detail.activation().inputs());
        assertEquals("It ran for more than 3s, the most that a run can take here", detail.outcome().orElseThrow().path("problems").path(0).path("message").asString());
        assertTrue(detail.outcome().orElseThrow().path("samples").path("seen").path("seen").asInt() > 0);
    }

    /* It would take a minute, and can take 3 seconds: the time that it waits for doesn't count */
    @Test
    void aStreamIsHeldBackThenEndsWithWhatItGave() throws Exception
    {
        var yaml = SLOW + """
              all:      { type: flow.all, in: slowly }
              result:   { type: flow.collect, in: all, config: { name: result } }
            """;
        var flow = this.flow(yaml);
        var run = this.run(flow, yaml, Map.of());
        this.await(() -> this.passed(run) > 0);
        assertEquals(Map.of("orders", Pace.GO_ON), this.scheduler.progress(run).paces());

        this.pace(run, "orders", "WAIT").statusCode(200);
        this.pace(run, "slowly", "WAIT").statusCode(409);
        this.pace(run, "orders", "HURRY").statusCode(400);
        this.pace("nope", "orders", "WAIT").statusCode(404);
        Thread.sleep(500);
        int given = this.passed(run);
        Thread.sleep(3_000);
        assertEquals(given, this.passed(run));
        assertEquals(State.RUNNING, this.state(run));
        assertEquals(Map.of("orders", Pace.WAIT), this.scheduler.progress(run).paces());

        this.pace(run, "orders", "GO_ON").statusCode(200);
        this.await(() -> this.passed(run) > given);
        this.pace(run, "orders", "STOP").statusCode(200);
        this.awaitState(run, State.SUCCEEDED);
        int kept = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow().path("results").path("result").path("seen").asInt();
        assertTrue(kept > given && kept < 100, "It kept " + kept + ", and had given " + given);
        this.pace(run, "orders", "GO_ON").statusCode(409);
    }

    @Test
    void whatCannotRunIsRefused()
    {
        var flow = this.flow(TOTALS);
        request().body(Map.of("yaml", TOTALS, "inputs", Map.of())).post("/api/flows/{id}/activations", flow.id()).then()
            .statusCode(400).body("status.metadata.problems[0].message", equalTo("a run needs a value for orders"));
        request().body(Map.of("yaml", TOTALS, "inputs", Map.of("orders", "a few"))).post("/api/flows/{id}/activations", flow.id()).then()
            .statusCode(400).body("status.metadata.problems[0].message", equalTo("orders takes a number from 0, but got a few"));
        request().body(Map.of("yaml", "steps:\n  a:\n", "inputs", Map.of())).post("/api/flows/{id}/activations", flow.id()).then()
            .statusCode(400).body("status.metadata.problems[0].step", equalTo("a"));
        assertEquals(0, this.activations.latest(Filter.of(flow.id()), FIRST).total());
    }

    @Test
    void theOldestActivationsAreForgotten()
    {
        var flow = this.flow(TOTALS);
        var runs = IntStream.range(0, 5).mapToObj(_ -> {
            var run = this.run(flow, TOTALS, Map.of("orders", "1"));
            this.awaitState(run, State.SUCCEEDED);
            return run;
        }).toList();
        this.await(() -> this.activations.latest(Filter.of(flow.id()), FIRST).total() == 3);
        assertEquals(runs.reversed().subList(0, 3), this.activations.latest(Filter.of(flow.id()), FIRST).items().stream().map(Activation::id).toList());

        for (int page = 1; page <= 3; page++)
            request().get("/api/activations?flow={id}&page={page}&size=1", flow.id(), page).then().body("payload.items.id", equalTo(List.of(runs.reversed().get(page - 1)))).body("payload.total", equalTo(3));
        request().get("/api/activations?flow={id}&page=4&size=1", flow.id()).then().statusCode(200).body("payload.items", equalTo(List.of())).body("payload.total", equalTo(3));
        request().get("/api/activations?flow={id}&page=-1&size=100000", flow.id()).then().statusCode(200).body("payload.items.size()", equalTo(3));
        request().get("/api/flows/{id}/going", flow.id()).then().body("payload", equalTo(0));
    }

    @Test
    void whatIsNotThereIsTold()
    {
        request().get("/api/flows/nope").then().statusCode(404).body("status.message", containsString("doesn't exist"));
        request().get("/api/activations/nope/news").then().statusCode(404);
        request().post("/api/activations/nope/stop").then().statusCode(404);
    }

    private ValidatableResponse pace(String run, String step, String pace)
    {
        return request().body(Map.of("step", step, "pace", pace)).put("/api/activations/{id}/pace", run).then();
    }

    /** How many orders went through the slow step. */
    private int passed(String run)
    {
        return this.scheduler.progress(run).given().getOrDefault("slowly", Map.of()).getOrDefault("value", 0);
    }

    /** Everything that is told, until it is over. */
    private String follow(String run, long last) throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(address().resolve("/api/activations/" + run + "/news")).timeout(PATIENCE).header("Last-Event-ID", String.valueOf(last)).build();
            var told = client.send(request, BodyHandlers.ofString());
            assertEquals(200, told.statusCode());
            return told.body();
        }
    }

    /** Stands for an object storage, which isn't the database, and takes more. */
    private static final class Elsewhere implements ValueStore
    {
        private final Map<String, Map<String, JsonNode>> kept = new ConcurrentHashMap<>();

        @Override
        public Room room()
        {
            return new Room(10_000, 20, 100_000_000);
        }

        @Override
        public void keep(String activation, Map<String, JsonNode> values)
        {
            this.kept.put(activation, values);
        }

        @Override
        public Map<String, JsonNode> find(String activation)
        {
            return this.kept.getOrDefault(activation, Map.of());
        }

        @Override
        public void forget(Collection<String> activations)
        {
            activations.forEach(this.kept::remove);
        }
    }
}
