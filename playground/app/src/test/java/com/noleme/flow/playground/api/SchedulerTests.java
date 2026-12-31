package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Asked;
import com.noleme.flow.playground.engine.activation.RunLimits;
import com.noleme.flow.playground.engine.setting.AppSettingStore;
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How many runs go on at once. What someone runs has two places here, and so have the schedules. */
abstract class SchedulerTests extends RunningPlayground
{
    /* A test that fails doesn't make the next ones fail */
    @AfterEach
    void giveThePlacesBack()
    {
        this.scheduler.resize(new RunLimits(2, 2));
    }

    @Test
    void theOthersWaitForTheirTurnAndAllCanBeStopped()
    {
        var flow = this.flow(SLOW);
        var runs = IntStream.range(0, 3).mapToObj(_ -> this.run(flow, SLOW, Map.of())).toList();
        this.awaitState(runs.get(0), State.RUNNING);
        this.awaitState(runs.get(1), State.RUNNING);
        assertEquals(State.QUEUED, this.state(runs.get(2)));
        request().delete("/api/flows/{id}", flow.id()).then().statusCode(409);
        this.await(() -> this.scheduler.progress(runs.get(0)).timings().containsKey("look"));

        request().get("/api/flows/{id}/going", flow.id()).then().body("payload", equalTo(3));
        request().post("/api/flows/nope/stop").then().statusCode(404);
        request().post("/api/flows/{id}/stop", flow.id()).then().statusCode(204);
        request().get("/api/flows/{id}/going", flow.id()).then().body("payload", equalTo(0));
        runs.forEach(run -> this.awaitState(run, State.STOPPED));
        assertTrue(this.activations.find(runs.get(2)).orElseThrow().startedAt().isEmpty());
        /* What it had is kept */
        assertTrue(this.activations.detail(runs.get(0)).flatMap(Activation.Detail::outcome).orElseThrow().path("samples").path("seen").path("seen").asInt() > 0);

        var last = this.run(flow, SLOW, Map.of());
        request().post("/api/activations/{id}/stop", last).then().statusCode(200);
        this.awaitState(last, State.STOPPED);
        request().delete("/api/flows/{id}", flow.id()).then().statusCode(204);
        request().get("/api/activations/{id}", runs.get(0)).then().statusCode(404);
    }

    @Test
    void theRunsOfSomeoneDontHoldTheSchedulesBack()
    {
        var runs = this.slowRuns(4);
        var flow = this.flow(TOTALS);
        this.schedule(flow, EACH_SECOND, Map.of("orders", "1"), true).statusCode(200);
        this.await(() -> !this.runs(flow, State.SUCCEEDED).isEmpty());
        assertEquals(State.QUEUED, this.state(runs.getLast()));
        request().delete("/api/flows/{id}/schedule", flow.id()).then().statusCode(204);
        runs.reversed().forEach(this.scheduler::askToStop);
        runs.forEach(run -> this.awaitState(run, State.STOPPED));
    }

    @Test
    void anAdminChangesHowManyRunsGoOnAtOnce()
    {
        var runs = this.slowRuns(4);
        this.awaitState(runs.get(1), State.RUNNING);
        request().get("/api/scheduler").then().statusCode(200).body("payload.manual", equalTo(Map.of("most", 2, "running", 2, "waiting", 2))).body("payload.scheduled.most", equalTo(2));

        this.resize(3, 5).statusCode(200).body("payload.manual.most", equalTo(3)).body("payload.scheduled.most", equalTo(5));
        this.awaitState(runs.get(2), State.RUNNING);
        assertEquals(State.QUEUED, this.state(runs.get(3)));
        /* What runs goes on, and the last one waits until less than one place is taken */
        this.resize(1, 2).statusCode(200).body("payload.manual", equalTo(Map.of("most", 1, "running", 3, "waiting", 1)));
        this.scheduler.askToStop(runs.get(0));
        this.scheduler.askToStop(runs.get(1));
        this.awaitState(runs.get(0), State.STOPPED);
        this.awaitState(runs.get(1), State.STOPPED);
        assertEquals(List.of(State.RUNNING, State.QUEUED), List.of(this.state(runs.get(2)), this.state(runs.get(3))));
        this.scheduler.askToStop(runs.get(2));
        this.awaitState(runs.get(3), State.RUNNING);

        for (var wrong : List.of(Map.of("manual", 0, "scheduled", 1), Map.of("manual", 1, "scheduled", 100_000)))
            request().body(wrong).put("/api/scheduler").then().statusCode(400).body("status.message", startsWith("Each of the two limits goes from 1 to 1000 runs"));
        request().body(Map.of("manual", 1)).put("/api/scheduler").then().statusCode(400);
        assertEquals(Optional.of(new RunLimits(1, 2)), bean(AppSettingStore.class).find("run-limits", RunLimits.class), "the last ones that were right, for the next start");
        this.resize(2, 2).statusCode(200);
        this.scheduler.askToStop(runs.get(3));
        this.awaitState(runs.get(3), State.STOPPED);
    }

    /* A program that waits for each answer never makes too many calls at once */
    @Test
    void aCallIsOverBeforeItsAnswer()
    {
        var flow = this.flow(TOTALS);
        var now = ZonedDateTime.now();
        var inputs = Map.of("orders", "1");
        var checked = this.flows.read(flow.workspace(), flow.yaml()).forRun(inputs, flow.at(now));
        var connections = this.flows.connect(checked);
        for (int i = 0; i < 20; i++)
        {
            var isOver = new AtomicBoolean();
            var called = this.scheduler.call(UUID.randomUUID().toString(), flow, checked, connections, inputs, now, PATIENCE, () -> isOver.set(true));
            assertTrue(isOver.get(), "call " + i);
            assertEquals(State.SUCCEEDED, called.state());
        }
    }

    @Test
    void whatAFormerServerLeftRunningIsLost()
    {
        var flow = this.flow(SLOW);
        var moment = ZonedDateTime.parse("2027-01-06T00:30:00+01:00[Europe/Paris]");
        var waiting = this.activations.ask(flow.id(), SLOW, "{}", Origin.MANUAL, moment);
        var running = this.activations.ask(flow.id(), SLOW, "{}", Origin.MANUAL, moment);
        assertTrue(this.activations.start(running));
        assertFalse(this.activations.start(running));
        assertTrue(this.activations.going(Instant.now()).stream().anyMatch(asked -> asked.id().equals(running)));
        assertTrue(this.activations.lose(running));
        assertFalse(this.activations.lose(running));
        assertEquals(State.LOST, this.state(running));
        assertEquals(List.of(moment), this.activations.queued().stream().filter(asked -> asked.id().equals(waiting)).map(Asked::moment).toList(), "it is still for that time");
        assertTrue(this.activations.askToStop(waiting));
        assertFalse(this.activations.askToStop(waiting));
    }

    /** Each of a flow of its own: a flow keeps three runs here. */
    private List<String> slowRuns(int many)
    {
        return IntStream.range(0, many).mapToObj(_ -> this.run(this.flow(SLOW), SLOW, Map.of())).toList();
    }

    private ValidatableResponse resize(int manual, int scheduled)
    {
        return request().body(Map.of("manual", manual, "scheduled", scheduled)).put("/api/scheduler").then();
    }
}
