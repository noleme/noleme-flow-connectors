package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.flow.FlowProperties;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.measure.store.MeasureStore;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Flows as they are written, checked, saved and listed. */
abstract class FlowTests extends RunningPlayground
{
    private final MeasureStore measures = bean(MeasureStore.class);
    private final int maxParallelism = bean(FlowProperties.class).maxParallelism();

    @Test
    void savesAFlowUnlessSomeoneElseDid()
    {
        var flow = this.flow("steps: {}");
        request().body(Map.of("version", 1, "yaml", TOTALS)).put("/api/flows/{id}", flow.id()).then().statusCode(200).body("payload.version", equalTo(2));
        request().body(Map.of("version", 1, "yaml", SLOW)).put("/api/flows/{id}", flow.id()).then().statusCode(409).body("status.message", containsString("since version 1"));
        request().get("/api/flows/{id}", flow.id()).then().statusCode(200).body("payload.yaml", equalTo(TOTALS));
        request().body(Map.of("version", 1, "yaml", SLOW)).put("/api/flows/{id}", "nope").then().statusCode(404);
        request().body(Map.of("name", flow.name().orElseThrow(), "yaml", "")).post("/api/flows").then().statusCode(409);
        request().body(Map.of("name", "../x", "yaml", "")).post("/api/flows").then().statusCode(400);
    }

    /* It can be tried before it has a name, which its first save asks for */
    @Test
    void aFlowIsNamedWhenItIsSaved()
    {
        var id = request().body(Map.of("title", "files-to-database", "yaml", TOTALS)).post("/api/flows").then().statusCode(200)
            .body("payload.name", nullValue()).body("payload.title", equalTo("files-to-database")).body("payload.version", equalTo(0)).extract().<String>path("payload.id");
        request().body(Map.of("yaml", "")).post("/api/flows").then().statusCode(400);
        var opened = this.flows.find(id).orElseThrow();
        request().body(Map.of("orders", Map.of("x", 1, "y", 2))).put("/api/flows/{id}/layout", id).then().statusCode(204);
        var run = this.run(opened, TOTALS, Map.of("orders", "3"));
        this.awaitState(run, State.SUCCEEDED);
        assertEquals("files-to-database", this.activations.find(run).orElseThrow().flowTitle());
        request().get("/api/flows/{id}/versions", id).then().body("payload", equalTo(List.of()));
        var named = "steps: { text: { type: flow.text, config: { text: '${flow.name}' } }, kept: { type: flow.collect, in: text, config: { name: text } } }";
        request().body(Map.of("yaml", named, "inputs", Map.of())).post("/api/flows/{id}/activations", id).then().statusCode(400).body("status.message", containsString("It has none until it is saved"));
        assertFalse(request().get("/api/modules").then().extract().<List<String>>path("payload.last().types.type").contains("flows." + id));
        this.schedule(opened, EACH_SECOND, Map.of("orders", "3"), true).statusCode(409).body("status.message", containsString("Save this flow first"));

        var taken = this.flow(SLOW).name().orElseThrow();
        request().body(Map.of("version", 0, "yaml", SLOW)).put("/api/flows/{id}", id).then().statusCode(409).body("status.message", containsString("no name yet"));
        request().body(Map.of("version", 0, "yaml", SLOW, "name", taken)).put("/api/flows/{id}", id).then().statusCode(409).body("status.message", containsString("already a flow named " + taken));
        request().body(Map.of("version", 0, "yaml", SLOW, "name", "../x")).put("/api/flows/{id}", id).then().statusCode(400);
        assertEquals(TOTALS, this.flows.find(id).orElseThrow().yaml());

        var name = "orders " + UUID.randomUUID();
        var first = Map.of("version", 0, "yaml", SLOW, "name", name);
        request().body(first).put("/api/flows/{id}", "nope").then().statusCode(404);
        request().body(first).put("/api/flows/{id}", id).then().statusCode(200)
            .body("payload.name", equalTo(name)).body("payload.title", equalTo(name)).body("payload.version", equalTo(1)).body("payload.yaml", equalTo(SLOW)).body("payload.layout.orders.x", equalTo(1.0f));
        request().body(first).put("/api/flows/{id}", id).then().statusCode(409).body("status.message", containsString("saved in the meantime, as " + name));
        request().get("/api/flows/{id}/versions", id).then().body("payload.version", equalTo(List.of(1)));
        request().get("/api/modules").then().body("payload.last().types.type", hasItems("flows." + name));
        assertEquals(1, this.activations.latest(Filter.of(id), new Page.Wanted(1, 5)).total());
    }

    /* Another flow uses it by its name, which stays */
    @Test
    void aFlowIsShownUnderAnotherTitle()
    {
        var flow = this.flow("description: Adds up\n" + TOTALS);
        var user = "steps: { totals: { type: 'flows.%s', config: { orders: 3 } } }".formatted(flow.name().orElseThrow());
        request().get("/api/flows/{id}", flow.id()).then().body("payload.title", equalTo(flow.name().orElseThrow()));
        request().body(Map.of("title", " Orders: \u00E9t\u00E9 & hiver ")).put("/api/flows/{id}/title", flow.id()).then().statusCode(204);
        request().get("/api/flows/{id}", flow.id()).then().body("payload.title", equalTo("Orders: \u00E9t\u00E9 & hiver")).body("payload.name", equalTo(flow.name().orElseThrow())).body("payload.version", equalTo(1));
        this.check(user).body("payload.problems", equalTo(List.of()));
        request().get("/api/modules").then().body("payload.last().types.find { it.type == 'flows." + flow.name().orElseThrow() + "' }.description", equalTo("Orders: \u00E9t\u00E9 & hiver. Adds up"));
        assertEquals("Orders: \u00E9t\u00E9 & hiver", this.activations.find(this.run(flow, TOTALS, Map.of("orders", "1"))).orElseThrow().flowTitle());

        for (var wrong : List.of(" ", "a\nb", "x".repeat(81)))
            request().body(Map.of("title", wrong)).put("/api/flows/{id}/title", flow.id()).then().statusCode(400);
        request().body(Map.of("title", "x")).put("/api/flows/{id}/title", "nope").then().statusCode(404);
    }

    /* The capitals don't count, and a flow that never ran is last in both orders */
    @Test
    void flowsAndRunsAreSorted() throws Exception
    {
        var workspace = this.workspace("");
        var mark = UUID.randomUUID().toString();
        var flows = new HashMap<String, SavedFlow>();
        for (var name : List.of("b", "C", "a", "never"))
        {
            flows.put(name, this.flows.create(workspace, name + " " + mark, TOTALS));
            Thread.sleep(5);
        }
        var runs = new HashMap<String, String>();
        for (var name : List.of("C", "a", "b", "C"))
        {
            var run = this.run(flows.get(name), TOTALS, Map.of("orders", "1"));
            this.awaitState(run, State.SUCCEEDED);
            runs.put(run, name);
            Thread.sleep(5);
        }

        BiConsumer<String, List<String>> flowsBy = (sort, names) -> request().get("/api/flows?workspace={id}&" + sort, workspace).then().statusCode(200)
            .body("payload.items.name", equalTo(names.stream().map(name -> name + " " + mark).toList()));
        flowsBy.accept("", List.of("a", "b", "C", "never"));
        flowsBy.accept("sort=NAME&order=DESC", List.of("never", "C", "b", "a"));
        flowsBy.accept("sort=SAVED&order=ASC", List.of("b", "C", "a", "never"));
        flowsBy.accept("sort=SAVED&order=DESC", List.of("never", "a", "C", "b"));
        flowsBy.accept("sort=LAST_RUN&order=DESC", List.of("C", "b", "a", "never"));
        flowsBy.accept("sort=LAST_RUN&order=ASC", List.of("a", "b", "C", "never"));
        flowsBy.accept("sort=LAST_RUN&order=DESC&page=2&size=3", List.of("never"));

        BiConsumer<String, List<String>> runsBy = (sort, names) -> assertEquals(names, request().get("/api/activations?workspace={id}&" + sort, workspace).then().statusCode(200)
            .extract().<List<String>>path("payload.items.id").stream().map(runs::get).toList());
        runsBy.accept("", List.of("C", "b", "a", "C"));
        runsBy.accept("sort=STARTED&order=ASC", List.of("C", "a", "b", "C"));
        runsBy.accept("sort=FLOW&order=ASC", List.of("a", "b", "C", "C"));
        runsBy.accept("sort=FLOW&order=DESC", List.of("C", "C", "b", "a"));
    }

    /* The other versions, and who edits the text, aren't concerned by a step that is moved */
    @Test
    void keepsWhereStepsArePut()
    {
        var flow = this.flow(TOTALS);
        request().get("/api/flows/{id}", flow.id()).then().body("payload.layout.size()", equalTo(0));
        request().body(Map.of("orders", Map.of("x", 10.5, "y", -20))).put("/api/flows/{id}/layout", flow.id()).then().statusCode(204);
        request().body(Map.of("version", 1, "yaml", SLOW)).put("/api/flows/{id}", flow.id()).then().statusCode(200).body("payload.version", equalTo(2)).body("payload.layout.orders.x", equalTo(10.5f)).body("payload.layout.orders.y", equalTo(-20.0f));
        request().body(Map.of()).put("/api/flows/{id}/layout", flow.id()).then().statusCode(204);
        assertEquals(Map.of(), this.flows.find(flow.id()).orElseThrow().layout());
        request().body(Map.of()).put("/api/flows/{id}/layout", "nope").then().statusCode(404);
        request().body("{\"orders\": 3}").put("/api/flows/{id}/layout", flow.id()).then().statusCode(400);
    }

    @Test
    void onlyOneOfSeveralSavesOfAVersionWins() throws Exception
    {
        var flow = this.flow("steps: {}");
        Callable<Integer> save = () -> {
            try {
                this.flows.save(flow.id(), 1, UUID.randomUUID().toString()).orElseThrow();
                return 1;
            }
            catch (Conflict _) {
                return 0;
            }
        };
        try (var all = Executors.newVirtualThreadPerTaskExecutor()) {
            int won = 0;
            for (var saved : all.invokeAll(IntStream.range(0, 16).mapToObj(_ -> save).toList()))
                won += saved.get();
            assertEquals(1, won);
        }
        assertEquals(2, this.flows.find(flow.id()).orElseThrow().version());
    }

    @Test
    void theVersionsOfAFlowStay()
    {
        var flow = this.flow("steps: {}");
        this.flows.save(flow.id(), 1, TOTALS);
        request().get("/api/flows/" + flow.id() + "/versions").then().statusCode(200).body("payload.version", equalTo(List.of(2, 1)));
        request().get("/api/flows/" + flow.id() + "/versions/1").then().body("payload.yaml", equalTo("steps: {}"));
        request().get("/api/flows/" + flow.id() + "/versions/3").then().statusCode(404);
    }

    @Test
    void tellsWhatIsWrongWithAText()
    {
        this.check("steps:\n  a: { type: nope.nope }").body("payload.problems.message", hasItems("there is no type nope.nope"));
        this.check(TOTALS.replace("last: 2", "last: 0")).body("payload.problems[0].step", equalTo("look")).body("payload.problems[0].setting", equalTo("last")).body("payload.problems[0].message", equalTo("takes 1 to 1000, but got 0"));
        this.check("steps:\n  a: {").body("payload.definition", equalTo(null)).body("payload.problems[0].message", containsString("Line "));
        this.check("a: [\nsteps:\n  b: { type: flow.all }").body("payload.problems[0].message", containsString("expected"));
        int tooMany = this.maxParallelism + 1;
        this.check(TOTALS.replace("seed: 7 }", "seed: 7 }, maxParallelism: " + tooMany)).body("payload.problems[0].step", equalTo("orders")).body("payload.problems[0].message", equalTo("maxParallelism is " + this.maxParallelism + " at most here, but got " + tooMany));
        this.check("").body("payload.problems[0].message", equalTo("The flow has no step yet"));
        this.check(TOTALS).body("payload.problems.size()", equalTo(0)).body("payload.inputs[0].key", equalTo("orders")).body("payload.inputs[0].schema.type", equalTo("number")).body("payload.definition.steps.keySet()", hasItems("how-many", "look"));
    }

    /* A value that no setting would have by itself is told before the run, and nothing starts */
    @Test
    void aSettingTakesWhatARunIsGiven()
    {
        var yaml = """
            steps:
              name:   { type: flow.input-string, config: { key: name, default: ada } }
              most:   { type: flow.input-number, config: { key: most, default: 2 } }
              words:  { type: flow.text, config: { text: "a,b,c from ${name}" } }
              list:   { type: flow.split, in: words }
              each:   { type: flow.each, in: list }
              look:   { type: flow.sample, in: each, config: { name: "of ${name}", last: "${most}" } }
              result: { type: flow.collect, in: words, config: { name: words } }
            """;
        var flow = this.flow(yaml);
        this.check(yaml).body("payload.problems", equalTo(List.of()));

        var bob = this.outcomeWith(flow, yaml, Map.of("name", "bob", "most", "3"));
        assertEquals("a,b,c from bob", bob.at("/results/words/value").asString());
        assertEquals(List.of("of bob"), List.copyOf(bob.at("/samples").propertyNames()));
        assertEquals(3, bob.at("/samples/of bob/value").size());
        assertEquals("a,b,c from ada", this.outcomeWith(flow, yaml, Map.of()).at("/results/words/value").asString());

        request().body(Map.of("yaml", yaml, "inputs", Map.of("most", "0"))).post("/api/flows/{id}/activations", flow.id()).then()
            .statusCode(400).body("status.message", equalTo("This flow can't run: look last: takes 1 to 1000, but got 0")).body("status.metadata.problems[0].setting", equalTo("last"));
        request().body(Map.of("yaml", yaml.replace("${most}", "${least}"))).post("/api/check").then()
            .body("payload.problems[0].message", equalTo("has ${least}, and there is no input or variable of that name. To write this text as it is, use $${least}"));
    }

    /* Without a default nor an example, there is nothing to check its settings with before that */
    @Test
    void aSettingTakesAnInputWithoutDefault()
    {
        var yaml = """
            steps:
              name:   { type: flow.input-string, config: { key: name } }
              most:   { type: flow.input-number, config: { key: most } }
              words:  { type: flow.text, config: { text: "a,b,c from ${name}" } }
              list:   { type: flow.split, in: words }
              each:   { type: flow.each, in: list }
              look:   { type: flow.sample, in: each, config: { name: look, last: "${most}" } }
              result: { type: flow.collect, in: words, config: { name: words } }
            """;
        var flow = this.flow(yaml);
        this.check(yaml).body("payload.problems", equalTo(List.of()));

        var bob = this.outcomeWith(flow, yaml, Map.of("name", "bob", "most", "2"));
        assertEquals("a,b,c from bob", bob.at("/results/words/value").asString());
        assertEquals(2, bob.at("/samples/look/value").size());

        request().body(Map.of("yaml", yaml, "inputs", Map.of("name", "bob"))).post("/api/flows/{id}/activations", flow.id()).then()
            .statusCode(400).body("status.message", equalTo("This flow can't run: most: a run needs a value for most"));
        request().body(Map.of("yaml", yaml, "inputs", Map.of("name", "bob", "most", "0"))).post("/api/flows/{id}/activations", flow.id()).then()
            .statusCode(400).body("status.message", equalTo("This flow can't run: look last: takes 1 to 1000, but got 0"));

        /* Told as an input of the step, when that is a flow */
        this.check("steps: { of: { type: flow.input-string, config: { key: of } }, used: { type: 'flows.%s', config: { name: '${of}', most: 1 } } }".formatted(flow.name().orElseThrow()))
            .body("payload.problems", equalTo(List.of()))
            .body("payload.inputs[0].takenBy", equalTo(List.of(Map.of("step", "used", "setting", "name", "input", "name"))));

        /* What only noleme-flow can tell waits too, and still comes before the run */
        var apart = """
            steps:
              most:  { type: flow.input-number, config: { key: most } }
              words: { type: flow.text, config: { text: "a,b,c" } }
              list:  { type: flow.split, in: words }
              one:   { type: flow.each, in: list }
              two:   { type: flow.each, in: list }
              both:  { type: flow.pair, in: [one, two] }
              look:  { type: flow.sample, in: both, config: { name: look, last: %s } }
            """;
        var told = this.check(apart.formatted("2")).extract().<String>path("payload.problems[0].message");
        assertNotNull(told);
        this.check(apart.formatted("\"${most}\"")).body("payload.problems", equalTo(List.of()));
        request().body(Map.of("yaml", apart.formatted("\"${most}\""), "inputs", Map.of("most", "2"))).post("/api/flows/{id}/activations", flow.id()).then()
            .statusCode(400).body("status.metadata.problems[0].message", equalTo(told));
    }

    /* With the connection that it shares, which its text doesn't have */
    @Test
    void aFlowIsWrittenInJava()
    {
        var yaml = """
            steps:
              place: { type: s3.at, config: { bucket: orders, key: a.json } }
              file:  { type: s3.read, connection: store, in: place }
              order: { type: commons.parse-json, in: file }
              kept:  { type: flow.collect, in: order, config: { name: order } }
            """;
        request().body(Map.of("yaml", yaml, "name", "one order")).post("/api/java").then().statusCode(200)
            .body("payload.className", equalTo("OneOrder"))
            .body("payload.text", containsString("public static Results of(S3Client store)"))
            .body("payload.text", containsString("new S3Store("))
            .body("payload.problems", equalTo(List.of()));
        var flow = this.flow("steps: {}");
        var told = "steps: { text: { type: flow.text, config: { text: '${flow.uid} ${now.date}' } }, kept: { type: flow.collect, in: text, config: { name: text } } }";
        request().body(Map.of("yaml", told, "name", "told", "flow", flow.id())).post("/api/java").then().statusCode(200)
            .body("payload.text", containsString("\"" + flow.id() + "\"")).body("payload.text", containsString("now.toLocalDate()"));
        request().get("/api/variables").then().statusCode(200).body("payload.name", hasItems("now.date", "now.time", "now.instant", "flow.uid", "flow.name", "flow.title", "run.uid", "run.started-at"));
        request().body(Map.of("yaml", TOTALS, "name", "totals")).post("/api/java").then().statusCode(200)
            .body("payload.problems[0].message", equalTo("only has steps that work in this application, so there is no Java to export"));
        var charted = """
            steps:
              rows:  { type: flow.list, config: { items: [{ day: 1, sales: 2 }] } }
              table: { type: dflib.table, in: rows }
              chart: { type: chart.bar, in: table }
              r1:    { type: flow.collect, in: chart, config: { name: chart } }
              r2:    { type: flow.collect, in: table, config: { name: table } }
            """;
        request().body(Map.of("yaml", charted, "name", "charted")).post("/api/java").then().statusCode(200)
            .body("payload.text", containsString("//     .pipe(new ChartDrawBars("))
            .body("payload.text", not(containsString("import com.noleme.flow.playground")));
        var stopped = """
            steps:
              when:  { type: flow.input-choice, config: { key: when, choices: ["true", "false"], default: "true" } }
              known: { type: flow.field, in: when, config: { field: value } }
              kept:  { type: flow.interrupt-if, in: [when, known], config: { when: "${when}" } }
              all:   { type: flow.collect, in: kept, config: { name: all } }
            """;
        request().body(Map.of("yaml", stopped, "name", "stopped")).post("/api/java").then().statusCode(200)
            .body("payload.text", equalTo(null))
            .body("payload.problems[0].message", containsString("can't be written in Java yet"));
        request().body(Map.of("yaml", "steps: [", "name", "broken")).post("/api/java").then().statusCode(200).body("payload.problems.size()", equalTo(1));
    }

    @Test
    void aFlowIsAStepOfAnother()
    {
        var name = this.flow(TOTALS).name().orElseThrow();
        var yaml = """
            steps:
              few:    { type: "flows.%1$s", config: { orders: 40 } }
              many:   { type: "flows.%1$s", config: { orders: 80 } }
              totals: { type: flow.collect, in: many.totals, config: { name: totals } }
            """.formatted(name);
        this.check(yaml).body("payload.problems", equalTo(List.of())).body("payload.inputs", equalTo(List.of()));
        this.check(yaml.replace("orders: 80", "orders: -4")).body("payload.problems[0].step", equalTo("many")).body("payload.problems[0].setting", equalTo("orders"));
        request().get("/api/modules").then().body("payload.find { it.name == 'flows' }.types.find { it.type == 'flows." + name + "' }.outputs.name", equalTo(List.of("totals")));
        request().body(Map.of("yaml", yaml, "step", "few")).post("/api/inside").then().statusCode(200).body("payload.nodes.label", equalTo(List.of("orders", "checked", "totals", "look")));

        var run = this.run(this.flow(yaml), yaml, Map.of());
        this.awaitState(run, State.SUCCEEDED);
        var outcome = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow();
        assertEquals(List.of("totals"), List.copyOf(outcome.path("results").propertyNames()));
        assertEquals(Set.of("few/rejected", "many/rejected"), Set.copyOf(outcome.path("samples").propertyNames()));
        assertEquals("few/look", outcome.at("/samples/few~1rejected/step").asString());
        assertEquals("totals", outcome.at("/results/totals/step").asString());
        /* What is inside isn't counted as what the step gave */
        assertEquals(Map.of("few", Map.of("totals", 1), "many", Map.of("totals", 1)), this.measures.find(run).orElseThrow().progress().given());

        /* No order is large enough for one of them, and the other goes on as the flow says */
        var changed = yaml.replace("orders: 40 }", "orders: 40 }, inside: { checked: { config: { minAmount: 100000000 } }, look: { config: { last: 1 } } }").replace("in: many.totals", "in: few.totals");
        this.check(changed).body("payload.problems", equalTo(List.of())).body("payload.definition.steps.few.inside.look.config.last", equalTo(1));
        request().body(Map.of("yaml", changed, "step", "few")).post("/api/inside").then().statusCode(200).body("payload.nodes.find { it.label == 'checked' }.step.config.minAmount", equalTo(1000));
        var other = this.run(this.flow(changed), changed, Map.of());
        this.awaitState(other, State.SUCCEEDED);
        var results = this.activations.detail(other).flatMap(Activation.Detail::outcome).orElseThrow();
        assertEquals(40, results.at("/samples/few~1rejected/seen").asInt());
        assertEquals(1, results.at("/samples/few~1rejected/value").size());
        assertEquals(2, results.at("/samples/many~1rejected/value").size());
        int tooMany = this.maxParallelism + 1;
        this.check(changed.replace("look: { config: { last: 1 }", "orders: { maxParallelism: " + tooMany)).body("payload.problems.setting", equalTo(List.of("inside.orders"))).body("payload.problems[0].message", containsString(this.maxParallelism + " at most here"));

        var greedy = this.flow(TOTALS.replace("seed: 7 }", "seed: 7 }, maxParallelism: " + tooMany)).name().orElseThrow();
        this.check(yaml.replace(name, greedy)).body("payload.problems.size()", equalTo(1)).body("payload.problems[0].message", containsString("maxParallelism is " + this.maxParallelism + " at most here"));
    }

    @Test
    void aSliceIsOpened()
    {
        var yaml = """
            steps:
              files: { type: s3.open, connection: store, config: {} }
              rows:  { type: jdbc.query, config: { sql: select 1 } }
              wrong: { type: jdbc.query }
            """;
        request().body(Map.of("yaml", yaml, "step", "rows")).post("/api/inside").then().statusCode(200)
            .body("payload.nodes.label", equalTo(Arrays.asList("connection", "run", null)))
            .body("payload.nodes.from", equalTo(List.of(List.of(), List.of("n0"), List.of("n1"))))
            .body("payload.outputs.value", equalTo("n2"));
        request().body(Map.of("yaml", yaml, "step", "files")).post("/api/inside").then().statusCode(200).body("payload.inputs.value", equalTo("in0"));
        request().body(Map.of("yaml", yaml, "step", "wrong")).post("/api/inside").then().statusCode(400);
    }

    @Test
    void theListingsAreFiltered()
    {
        var team = request().body(Map.of("name", "Filters " + UUID.randomUUID())).post("/api/workspaces").then().statusCode(200).extract().<String>path("payload.id");
        var ids = Stream.of("100%_sure", "Other", "Third").map(title -> {
            var flow = this.flow(SLOW);
            request().body(Map.of("title", title)).put("/api/flows/{id}/title", flow.id()).then().statusCode(204);
            request().body(Map.of("workspace", team)).put("/api/flows/{id}/workspace", flow.id()).then().statusCode(204);
            return flow;
        }).toList();
        this.schedule(ids.get(0), Map.of("kind", "every", "many", 1, "unit", "DAYS"), Map.of(), true).statusCode(200);
        this.schedule(ids.get(1), Map.of("kind", "every", "many", 1, "unit", "DAYS"), Map.of(), false).statusCode(200);
        var titles = (BiConsumer<Map<String, ?>, List<String>>) (asked, expected) ->
            request().queryParam("workspace", team).queryParams(asked).get("/api/flows").then().statusCode(200).body("payload.items.title", equalTo(expected)).body("payload.total", equalTo(expected.size()));
        titles.accept(Map.of(), List.of("100%_sure", "Other", "Third"));
        titles.accept(Map.of("name", "oTHER"), List.of("Other"));
        titles.accept(Map.of("name", "0%_s"), List.of("100%_sure"));
        titles.accept(Map.of("name", "o_her"), List.of());
        titles.accept(Map.of("name", ids.get(2).name().orElseThrow()), List.of("Third"));
        titles.accept(Map.of("trigger", "SCHEDULE"), List.of("100%_sure"));
        titles.accept(Map.of("trigger", "PAUSED"), List.of("Other"));
        titles.accept(Map.of("trigger", "NONE"), List.of("Third"));
        titles.accept(Map.of("trigger", "NONE", "name", "other"), List.of());
        this.save(ids.get(0), 1, ORDER);
        this.endpoint(ids.get(0), "said", "TEXT", List.of("who"), Map.of("shop", "here")).statusCode(200);
        titles.accept(Map.of("trigger", "API"), List.of("100%_sure"));
        request().body(Map.of("result", "said", "isOn", false)).put("/api/flows/{id}/endpoint", ids.get(0).id()).then().statusCode(200);
        titles.accept(Map.of("trigger", "API"), List.of());
        titles.accept(Map.of("trigger", "PAUSED"), List.of("100%_sure", "Other"));
        request().get("/api/flows/named/{name}", ids.get(2).name().orElseThrow()).then().statusCode(200).body("payload.id", equalTo(ids.get(2).id()));
        request().get("/api/flows/named/nope").then().statusCode(404);

        var done = this.run(ids.get(2), TOTALS, Map.of("orders", "1"));
        this.awaitState(done, State.SUCCEEDED);
        var stopped = this.run(ids.get(1), SLOW, Map.of());
        this.awaitState(stopped, State.RUNNING);
        this.scheduler.askToStop(stopped);
        this.awaitState(stopped, State.STOPPED);
        var runs = (BiConsumer<Map<String, ?>, List<String>>) (asked, expected) ->
            request().queryParam("workspace", team).queryParams(asked).get("/api/activations").then().statusCode(200).body("payload.items.id", equalTo(expected)).body("payload.total", equalTo(expected.size()));
        runs.accept(Map.of(), List.of(stopped, done));
        runs.accept(Map.of("state", "STOPPED"), List.of(stopped));
        runs.accept(Map.of("state", "SUCCEEDED", "flow", ids.get(1).id()), List.of());
        runs.accept(Map.of("flow", ids.get(2).id()), List.of(done));
        runs.accept(Map.of("within", 3600), List.of(stopped, done));
        runs.accept(Map.of("within", 0), List.of());
        runs.accept(Map.of("lasted", 0), List.of(stopped, done));
        runs.accept(Map.of("lasted", 3600), List.of());
    }

    @Test
    void anotherSiteCannotAsk()
    {
        given().header("Host", "evil.example").get("/api/flows").then().statusCode(400);
        given().contentType(ContentType.JSON).body(Map.of("yaml", "")).post("/api/check").then().statusCode(403);
    }
}
