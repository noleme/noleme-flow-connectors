package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.workspace.Workspace;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What Kubernetes and Prometheus ask, on a port of their own. */
@QuarkusTest
class ManagementTest extends RunningPlayground
{
    @TestHTTPResource(value = "/health", management = true) URI health;
    @TestHTTPResource(value = "/metrics", management = true) URI metrics;

    @Test
    void tellsWhetherItWorks()
    {
        given().get(this.health + "/started").then().statusCode(200).body("status", equalTo("UP"));
        given().get(this.health + "/ready").then().statusCode(200).body("checks.name", hasItem(containsString("Database")));
        /* A start again would lose the runs, and wouldn't bring the database back */
        given().get(this.health + "/live").then().statusCode(200).body("checks.size()", equalTo(0));
    }

    /** They ask with the address of the pod, which is none of the names of the playground. */
    @Test
    void answersToAnyName()
    {
        given().header("Host", "10.1.2.3:9190").get(this.health + "/ready").then().statusCode(200);
        given().header("Host", "10.1.2.3:9190").get(this.metrics).then().statusCode(200);
    }

    @Test
    void isNotOnThePortOfThePage()
    {
        for (var path : List.of("/q/health/ready", "/q/metrics"))
            assertFalse(given().get(path).asString().matches("(?s).*(\"UP\"|playground_runs).*"), path);
    }

    @Test
    void countsTheRuns()
    {
        double before = this.metric("playground_runs_ended_total{origin=\"manual\",state=\"succeeded\"}");
        this.awaitState(this.run(this.flow(TOTALS), TOTALS, Map.of("orders", "3")), State.SUCCEEDED);
        this.await(() -> this.metric("playground_runs_ended_total{origin=\"manual\",state=\"succeeded\"}") == before + 1);

        var slow = this.run(this.flow(SLOW), SLOW, Map.of());
        this.await(() -> this.metric("playground_runs_running{origin=\"manual\"}") == 1);
        request().post("/api/activations/{id}/stop", slow);
        this.awaitState(slow, State.STOPPED);
        this.await(() -> this.metric("playground_runs_running{origin=\"manual\"}") == 0);
        assertEquals(0, this.metric("playground_runs_waiting{origin=\"scheduled\"}"));
        assertTrue(this.metric("playground_runs_ended_total{origin=\"manual\",state=\"stopped\"}") >= 1);
    }

    /** Each address would be counted apart: there is no end to them. */
    @Test
    void countsTheRequestsByWhatTheyAskNotByTheirIds()
    {
        given().get("/api/flows/an-id");
        given().header("Host", "elsewhere.example.com").get("/api/flows/an-id").then().statusCode(400);
        given().get("/api/nothing/an-id");
        this.await(() -> given().get(this.metrics).asString().contains("uri=\"/api/flows/{id}\""));
        assertFalse(given().get(this.metrics).asString().contains("an-id"));
    }

    /** Its steps are those of the file, and what it did stays when it's deleted: Prometheus is what forgets. */
    @Test
    void tellsWhatASavedFlowDid()
    {
        var flow = this.flow(TOTALS);
        this.awaitState(this.run(flow, TOTALS, Map.of("orders", "3")), State.SUCCEEDED);
        var name = flow.name().orElseThrow();

        this.await(() -> this.metric("playground_flow_runs_ended_total{flow=\"" + name + "\",origin=\"manual\",state=\"succeeded\"}") == 1);
        this.await(() -> this.metric("playground_run_duration_seconds_count{flow=\"" + name + "\",origin=\"manual\"}") == 1);
        assertTrue(this.has("noleme_flow_step_seconds_count", "flow=\"" + name + "\"", "step=\"checked\""));

        request().delete("/api/flows/{id}", flow.id()).then().statusCode(204);
        assertEquals(1, this.metric("playground_flow_runs_ended_total{flow=\"" + name + "\",origin=\"manual\",state=\"succeeded\"}"));
    }

    /** Each draft would leave series behind otherwise. */
    @Test
    void countsTheFlowsThatWereNeverSavedTogether()
    {
        var name = "playground_flow_runs_ended_total{flow=\"(unsaved)\",origin=\"manual\",state=\"succeeded\"}";
        double before = this.metric(name);
        for (var draft : List.of(this.flows.open(Workspace.DEFAULT, "a draft", TOTALS), this.flows.open(Workspace.DEFAULT, "another one", TOTALS)))
            this.awaitState(this.run(draft, TOTALS, Map.of("orders", "3")), State.SUCCEEDED);
        this.await(() -> this.metric(name) == before + 2);
        assertFalse(this.has("noleme_flow_step_seconds_count", "flow=\"(unsaved)\""));
    }

    @Test
    void tellsHowTheConnectionsToTheDatabaseAre()
    {
        assertTrue(given().get(this.metrics).asString().contains("agroal_active_count{datasource="));
    }

    private boolean has(String name, String... labels)
    {
        return given().get(this.metrics).asString().lines().anyMatch(line -> line.startsWith(name + "{") && Stream.of(labels).allMatch(line::contains));
    }

    /** 0 if it isn't there yet. */
    private double metric(String name)
    {
        return given().get(this.metrics).asString().lines()
            .filter(line -> line.startsWith(name + " "))
            .mapToDouble(line -> Double.parseDouble(line.substring(name.length() + 1)))
            .findFirst().orElse(0)
        ;
    }
}
