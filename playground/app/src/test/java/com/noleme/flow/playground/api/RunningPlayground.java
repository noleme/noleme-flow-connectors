package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.activation.Scheduler;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.workspace.Badge;
import com.noleme.flow.playground.engine.workspace.Workspace;
import com.noleme.flow.playground.engine.workspace.Workspaces;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import jakarta.enterprise.inject.spi.CDI;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The application as it runs, which each class of tests asks about one resource. {@link SqliteTest} and {@link PostgresqlTest} run them all, each on its database.
 */
abstract class RunningPlayground
{
    final ActivationStore activations = bean(ActivationStore.class);
    final Flows flows = bean(Flows.class);
    final Scheduler scheduler = bean(Scheduler.class);
    final Workspaces workspaces = bean(Workspaces.class);

    static final Duration PATIENCE = Duration.ofSeconds(10);
    static final Page.Wanted FIRST = new Page.Wanted(1, 10);
    static final String TOTALS = """
        steps:
          how-many: { type: flow.input-number, config: { key: orders, min: 0 } }
          orders:   { type: shop.make-orders, in: how-many, config: { seed: 7 } }
          checked:  { type: shop.check-orders, in: orders, config: { minAmount: 1000, currencies: [EUR] } }
          totals:   { type: shop.total-by-customer, in: checked.valid }
          report:   { type: flow.collect, in: totals, config: { name: totals } }
          look:     { type: flow.sample, in: checked.rejected, config: { name: rejected, last: 2 } }
        """;
    /* Would last a minute */
    static final String SLOW = """
        steps:
          how-many: { type: flow.input-number, config: { key: orders, default: 600 } }
          orders:   { type: shop.make-orders, in: how-many, config: { seed: 7 } }
          slowly:   { type: flow.slow-down, in: orders, config: { each: PT0.1S } }
          look:     { type: flow.sample, in: slowly, config: { name: seen, last: 1 } }
        """;

    /* What each kind of input becomes, and what a call can't give */
    static final String ORDER = """
        steps:
          who:    { type: flow.input-string, config: { key: who } }
          many:   { type: flow.input-number, config: { key: many, default: 1, min: 1 } }
          order:  { type: flow.input-json, config: { key: order, default: {} } }
          tags:   { type: flow.input-list, config: { key: tags, default: [] } }
          shop:   { type: flow.input-string, config: { key: shop } }
          one:    { type: flow.pair, in: [who, many], config: { value: who, other: many } }
          two:    { type: flow.pair, in: [order, tags], config: { value: order, other: tags } }
          both:   { type: flow.merge, in: [one, two] }
          all:    { type: flow.collect, in: both, config: { name: all } }
          hello:  { type: flow.text, config: { text: "Hello ${who}, é, from ${shop}" } }
          said:   { type: flow.collect, in: hello, config: { name: said } }
        """;

    static final Map<String, ?> EACH_SECOND = Map.of("kind", "every", "many", 1, "unit", "SECONDS");
    static final Map<String, ?> ALWAYS = Map.of("kind", "always");

    /** Quarkus injects nothing in a class that is nested in a test. */
    static <T> T bean(Class<T> type)
    {
        return CDI.current().select(type).get();
    }

    static URI address()
    {
        return URI.create(RestAssured.baseURI + ":" + RestAssured.port);
    }

    static RequestSpecification request()
    {
        return given().contentType(ContentType.JSON).header("X-Requested-With", "JavaScript");
    }

    ValidatableResponse check(String yaml)
    {
        return request().body(Map.of("yaml", yaml)).post("/api/check").then().statusCode(200);
    }

    SavedFlow flow(String yaml)
    {
        return this.flows.create(Workspace.DEFAULT, "flow " + UUID.randomUUID(), yaml);
    }

    /** With these connections. */
    String workspace(String yaml)
    {
        var made = this.workspaces.create("workspace " + UUID.randomUUID(), "");
        return this.workspaces.save(made.id(), made.version(), made.name(), "", Badge.NONE, yaml).id();
    }

    void save(SavedFlow flow, long version, String yaml)
    {
        request().body(Map.of("version", version, "yaml", yaml)).put("/api/flows/{id}", flow.id()).then().statusCode(200);
    }

    ValidatableResponse schedule(SavedFlow flow, Map<String, ?> when, Map<String, String> inputs, boolean isOn)
    {
        return request().body(Map.of("when", when, "inputs", inputs, "isOn", isOn)).put("/api/flows/{id}/schedule", flow.id()).then();
    }

    ValidatableResponse endpoint(SavedFlow flow, String result, String format, List<String> asked, Map<String, String> inputs)
    {
        return request().body(Map.of("result", result, "format", format, "asked", asked, "inputs", inputs, "isOn", true)).put("/api/flows/{id}/endpoint", flow.id()).then();
    }

    String run(SavedFlow flow, String yaml, Map<String, String> inputs)
    {
        return request().body(Map.of("yaml", yaml, "inputs", inputs)).post("/api/flows/{id}/activations", flow.id()).then().statusCode(200).extract().path("payload.id");
    }

    JsonNode outcomeWith(SavedFlow flow, String yaml, Map<String, String> inputs)
    {
        var run = this.run(flow, yaml, inputs);
        this.awaitState(run, State.SUCCEEDED);
        return this.activations.detail(run).orElseThrow().outcome().orElseThrow();
    }

    List<Activation> runs(SavedFlow flow, State state)
    {
        return this.activations.latest(Filter.of(flow.id()), FIRST).items().stream().filter(run -> run.state() == state).toList();
    }

    State state(String run)
    {
        return this.activations.find(run).orElseThrow().state();
    }

    void awaitState(String run, State state)
    {
        try {
            this.await(() -> this.state(run) == state);
        }
        catch (AssertionError e) {
            throw new AssertionError(run + " is " + this.state(run) + " and not " + state + ": " + this.activations.detail(run).flatMap(Activation.Detail::outcome), e);
        }
    }

    void await(Callable<Boolean> isThere)
    {
        long end = System.nanoTime() + PATIENCE.toNanos();
        try {
            while (!isThere.call())
            {
                assertTrue(System.nanoTime() < end, "It doesn't come");
                Thread.sleep(20);
            }
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
