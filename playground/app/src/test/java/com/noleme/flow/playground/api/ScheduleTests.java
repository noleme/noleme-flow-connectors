package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.schedule.Schedules;
import com.noleme.flow.playground.storage.Database;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Flows that run by themselves. */
abstract class ScheduleTests extends RunningPlayground
{
    private final Database database = bean(Database.class);
    private final Schedules schedules = bean(Schedules.class);

    @Test
    void aFlowRunsAtItsTurns()
    {
        var yaml = """
            steps:
              day:  { type: flow.input-date, config: { key: day } }
              kept: { type: flow.collect, in: day, config: { name: day } }
            """;
        var flow = this.flow(yaml);
        this.schedule(flow, EACH_SECOND, Map.of(), true).statusCode(400).body("status.message", containsString("day"));
        this.schedule(flow, EACH_SECOND, Map.of("day", "${yesterday}"), true).statusCode(200).body("payload.schedule.when.unit", equalTo("SECONDS")).body("payload.next.size()", equalTo(3));
        this.await(() -> this.runs(flow, State.SUCCEEDED).size() >= 2);
        var run = this.runs(flow, State.SUCCEEDED).getFirst();
        assertEquals(Origin.SCHEDULED, run.origin());
        assertEquals(Map.of("day", LocalDate.now().minusDays(1).toString()), run.inputs());

        /* Another text is saved, which can't run */
        assertTrue(this.flows.save(flow.id(), 1, yaml.replace("flow.collect", "flow.nope")).isPresent());
        this.await(() -> !this.runs(flow, State.FAILED).isEmpty());
        assertThat(this.activations.detail(this.runs(flow, State.FAILED).getFirst().id()).orElseThrow().outcome().orElseThrow().path("problems").toString(), containsString("flow.nope"));

        this.schedule(flow, EACH_SECOND, Map.of(), false).statusCode(200).body("payload.next", equalTo(List.of()));
        request().delete("/api/flows/{id}/schedule", flow.id()).then().statusCode(204);
        request().get("/api/flows/{id}/schedule", flow.id()).then().statusCode(200).body("payload", equalTo(null));
    }

    /* The run was for that time, whenever it starts */
    @Test
    void theVariablesOfATurnAreThoseOfItsTime()
    {
        var yaml = """
            steps:
              day:  { type: flow.input-string, config: { key: day } }
              text: { type: flow.text, config: { text: "${now.date} ${now.time} ${flow.name} ${now.instant} ${run.uid} ${run.started-at}" } }
              kept: { type: flow.collect, in: text, config: { name: text } }
              too:  { type: flow.collect, in: day, config: { name: day } }
            """;
        var flow = this.flow(yaml);
        this.schedule(flow, Map.of("kind", "cron", "expression", "30 0 1 1 *", "zone", "Asia/Tokyo"), Map.of("day", "${now.date}"), true).statusCode(200);
        this.schedule(flow, EACH_SECOND, Map.of("day", "${test.nothing}"), true).statusCode(400).body("status.message", containsString("there is no value for ${test.nothing}"));
        /* It is given its inputs before it starts */
        this.schedule(flow, EACH_SECOND, Map.of("day", "${run.uid}"), true).statusCode(400).body("status.message", containsString("there is no value for ${run.uid}"));
        /* The last one that has come, as a run is only for that one: it is 1 January in Tokyo, and still 31 December in UTC */
        var turn = ZonedDateTime.now(ZoneId.of("Asia/Tokyo")).minusMinutes(30).withDayOfYear(1).with(LocalTime.of(0, 30));
        assertEquals(1, this.database.update("update schedules set next_at = ? where flow = ?", turn.toInstant().toEpochMilli(), flow.id()));
        this.await(() -> !this.runs(flow, State.SUCCEEDED).isEmpty());
        var run = this.runs(flow, State.SUCCEEDED).getFirst();
        assertEquals(Map.of("day", turn.getYear() + "-01-01"), run.inputs());
        assertThat(this.activations.detail(run.id()).orElseThrow().outcome().orElseThrow().toString(), containsString(turn.getYear() + "-01-01 00-30-00 " + flow.name().orElseThrow() + " " + (turn.getYear() - 1) + "-12-31T15:30:00Z " + run.id() + " " + run.startedAt().orElseThrow().toString().substring(0, 10)));
        request().delete("/api/flows/{id}/schedule", flow.id()).then().statusCode(204);
    }

    /* As a program would, which only sends what it has to say */
    @Test
    void aScheduleIsToldWhatItLacks()
    {
        var flow = this.flow(SLOW);
        var path = "/api/flows/" + flow.id() + "/schedule";
        request().body(Map.of("when", ALWAYS, "isOn", false)).put(path).then().statusCode(200).body("payload.schedule.inputs", equalTo(Map.of()));
        request().body(Map.of("when", ALWAYS, "isOn", false)).post(path + "/check").then().statusCode(200);
        request().body(Map.of("isOn", true)).put(path).then().statusCode(400).body("status.message", equalTo("when is missing: it says when the flow runs"));
        for (var one : List.of(path, "/api/flows/" + flow.id() + "/endpoint"))
            request().body("null").put(one).then().statusCode(400).body("status.message", equalTo("This takes an object in JSON, but got nothing"));
    }

    @Test
    void aScheduleThatNeverComesIsRefused()
    {
        var flow = this.flow(SLOW);
        for (var wrong : List.of(Map.of("kind", "cron", "expression", "nightly", "zone", "UTC"), Map.of("kind", "cron", "expression", "0 2 * * *", "zone", "Mars"), Map.of("kind", "every", "many", 0, "unit", "HOURS")))
            this.schedule(flow, wrong, Map.of(), true).statusCode(400).body("status.message", not(blankOrNullString()));
        this.schedule(flow, Map.of("kind", "cron", "expression", "0 2 * * *", "zone", "Mars"), Map.of(), true).body("status.message", equalTo("There is no time zone Mars"));
        request().body(Map.of("when", Map.of("kind", "cron", "expression", "0 2 * * *", "zone", "UTC"), "inputs", Map.of(), "isOn", true)).post("/api/flows/{id}/schedule/check", flow.id()).then().statusCode(200).body("payload.next[0]", endsWith("T02:00:00Z"));
        assertEquals(Optional.empty(), this.schedules.find(flow.id()));
    }

    @Test
    void theTurnsThatWereMissedMakeOneRun() throws Exception
    {
        var flow = this.flow(TOTALS);
        this.schedule(flow, Map.of("kind", "every", "many", 1, "unit", "HOURS"), Map.of("orders", "1"), true).statusCode(200);
        /* As if the server had been off since then */
        var planned = Instant.now().truncatedTo(ChronoUnit.MILLIS).minus(Duration.ofMinutes(10 * 60 + 20));
        assertEquals(1, this.database.update("update schedules set next_at = ? where flow = ?", planned.toEpochMilli(), flow.id()));
        this.await(() -> !this.runs(flow, State.SUCCEEDED).isEmpty());
        assertEquals(Optional.of(planned.plus(Duration.ofHours(11))), this.schedules.find(flow.id()).orElseThrow().next());
        Thread.sleep(1_500);
        assertEquals(1, this.activations.latest(Filter.of(flow.id()), FIRST).total());
        assertTrue(this.flows.delete(flow.id()));
        assertEquals(Optional.empty(), this.schedules.find(flow.id()));
    }

    @Test
    void aTurnIsSkippedWhileTheFlowStillRuns()
    {
        var flow = this.flow(SLOW);
        var run = this.run(flow, SLOW, Map.of());
        this.schedule(flow, EACH_SECOND, Map.of(), true).statusCode(200);
        this.await(() -> this.schedules.find(flow.id()).orElseThrow().skipped() >= 1);
        assertEquals(List.of(run), this.activations.latest(Filter.of(flow.id()), FIRST).items().stream().map(Activation::id).toList());
        request().delete("/api/flows/{id}/schedule", flow.id()).then().statusCode(204);
        this.scheduler.askToStopAll(flow.id());
        this.awaitState(run, State.STOPPED);
    }

    @Test
    void aFlowThatIsAlwaysActiveRunsUntilSomeoneStopsIt() throws Exception
    {
        var flow = this.flow(SLOW);
        this.schedule(flow, ALWAYS, Map.of(), true).statusCode(200);
        this.await(() -> !this.runs(flow, State.RUNNING).isEmpty());
        var run = this.runs(flow, State.RUNNING).getFirst();
        assertEquals(Origin.ALWAYS, run.origin());
        request().body(Map.of("yaml", SLOW, "inputs", Map.of())).post("/api/flows/{id}/activations", flow.id()).then().statusCode(400).body("status.message", containsString("always active"));
        /* Longer than any other run can take here */
        Thread.sleep(3_500);
        assertEquals(State.RUNNING, this.state(run.id()));

        /* Set again, it runs with what it is given then */
        this.schedule(flow, ALWAYS, Map.of("orders", "500"), true).statusCode(200);
        this.awaitState(run.id(), State.STOPPED);
        this.await(() -> !this.runs(flow, State.RUNNING).isEmpty());
        var second = this.runs(flow, State.RUNNING).getFirst();
        assertEquals("500", second.inputs().get("orders"));

        request().post("/api/activations/{id}/stop", second.id()).then().statusCode(200);
        this.awaitState(second.id(), State.STOPPED);
        assertFalse(this.schedules.find(flow.id()).orElseThrow().isOn());
        Thread.sleep(1_500);
        assertEquals(2, this.activations.latest(Filter.of(flow.id()), FIRST).total());
    }

    @Test
    void aFlowThatIsAlwaysActiveStartsAgainWithWhatIsSaved()
    {
        var flow = this.flow(SLOW);
        this.schedule(flow, ALWAYS, Map.of("orders", "500"), true).statusCode(200);
        this.await(() -> !this.runs(flow, State.RUNNING).isEmpty());
        var first = this.runs(flow, State.RUNNING).getFirst();

        /* It isn't complete yet: what works goes on */
        this.save(flow, 1, SLOW.replace("shop.make-orders", "shop.make"));
        assertEquals(Optional.empty(), this.activations.find(first.id()).orElseThrow().stopAskedAt());
        var last = SLOW.replace("PT0.1S", "PT0.2S");
        this.save(flow, 2, last);
        this.awaitState(first.id(), State.STOPPED);
        this.await(() -> !this.runs(flow, State.RUNNING).isEmpty());
        var second = this.activations.detail(this.runs(flow, State.RUNNING).getFirst().id()).orElseThrow();
        assertEquals(last, second.yaml());
        assertEquals("500", second.activation().inputs().get("orders"));
        assertTrue(this.schedules.find(flow.id()).orElseThrow().isOn());

        request().delete("/api/flows/{id}/schedule", flow.id()).then().statusCode(204);
        this.awaitState(second.activation().id(), State.STOPPED);
    }

    /* What it took isn't left half done, and the next one goes on from there */
    @Test
    void aFlowThatNeverEndsCompletesWhatItTook()
    {
        var yaml = "steps: { rings: { type: com.acme.doors.rings }, look: { type: flow.sample, in: rings, config: { name: rang } } }";
        var flow = this.flow(yaml);
        this.schedule(flow, ALWAYS, Map.of(), true).statusCode(200);
        var first = this.ringing(flow);
        this.save(flow, 1, yaml.replace("rang", "heard"));
        this.awaitState(first, State.SUCCEEDED);
        var second = this.ringing(flow);
        request().post("/api/activations/{id}/stop", second).then().statusCode(200).body("payload.stopAskedAt", notNullValue());
        this.awaitState(second, State.SUCCEEDED);
        assertFalse(this.schedules.find(flow.id()).orElseThrow().isOn());

        var slow = yaml.replace("look:", "slowly: { type: flow.slow-down, in: rings, config: { each: PT1M } }, look:");
        var third = this.run(flow, slow, Map.of());
        this.await(() -> this.scheduler.progress(third).given().containsKey("rings"));
        for (var isNow : List.of(false, false, true))
        {
            assertEquals(State.RUNNING, this.state(third));
            request().post("/api/activations/{id}/stop?now={now}", third, isNow).then().statusCode(200);
        }
        this.awaitState(third, State.STOPPED);
    }

    private String ringing(SavedFlow flow)
    {
        this.await(() -> this.runs(flow, State.RUNNING).stream().anyMatch(run -> this.scheduler.progress(run.id()).given().containsKey("rings")));
        return this.runs(flow, State.RUNNING).getFirst().id();
    }

    @Test
    void aFlowThatIsAlwaysActiveStartsAgain()
    {
        var flow = this.flow(TOTALS);
        this.schedule(flow, ALWAYS, Map.of("orders", "1"), true).statusCode(200);
        this.await(() -> this.runs(flow, State.SUCCEEDED).size() >= 2);
        request().delete("/api/flows/{id}/schedule", flow.id()).then().statusCode(204);
    }
}
