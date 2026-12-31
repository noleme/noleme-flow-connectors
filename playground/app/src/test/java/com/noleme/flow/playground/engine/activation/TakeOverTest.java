package com.noleme.flow.playground.engine.activation;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.api.PostgresqlTest;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Format;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Verb;
import com.noleme.flow.playground.engine.endpoint.Endpoints;
import com.noleme.flow.playground.engine.endpoint.FailedCall;
import com.noleme.flow.playground.engine.endpoint.FailedCall.Reason;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.workspace.Workspace;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.runtime.ShutdownDelayInitiatedEvent;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a server does with the activations and the limits of the one before it, with activations that it lost sight of, and with calls when it
 * stops itself. On PostgreSQL, where a run is as fast as what the server makes when it starts.
 */
@QuarkusTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestProfile(TakeOverTest.AfterAnotherServer.class)
class TakeOverTest
{
    @Inject ActivationStore activations;
    @Inject Scheduler scheduler;
    @Inject Endpoints endpoints;
    @Inject Flows flows;
    @Inject MeterRegistry meters;

    private static final String YAML = "steps: { a: { type: flow.text, config: { text: one } }, b: { type: flow.collect, in: a, config: { name: said } } }";
    private static final List<String> WAITED = IntStream.range(0, 12).mapToObj(i -> "waited-" + i).toList();

    @Test
    void whatWaitedRunsAndWhatRanIsLost() throws InterruptedException
    {
        for (var id : WAITED)
            this.awaitState(State.SUCCEEDED, id);
        this.awaitState(State.LOST, "ran");
        this.awaitState(State.LOST, "called");
        assertTrue(this.meters.get("playground.flow.runs.ended").tags("flow", "flow", "origin", "scheduled", "state", "lost").counter().count() >= 1);
    }

    @Test
    void theLimitsThatAnAdminSetReplaceThoseOfTheConfiguration()
    {
        assertEquals(List.of(3, 4), List.of(this.scheduler.places().most(), this.scheduler.scheduledPlaces().most()));
    }

    @Test
    void whatNothingFollowsIsFound() throws InterruptedException
    {
        /* The answer of the database didn't come: this server doesn't know that it has them */
        var ran = this.activations.ask("flow", YAML, "{}", Origin.MANUAL, ZonedDateTime.now());
        assertTrue(this.activations.start(ran));
        var waits = this.activations.ask("flow", YAML, "{}", Origin.MANUAL, ZonedDateTime.now());
        var called = this.activations.ask("flow", YAML, "{}", Origin.CALL, ZonedDateTime.now());
        this.scheduler.takeOver(Instant.now().minus(Duration.ofMinutes(1)));
        this.awaitState(State.LOST, ran);
        this.awaitState(State.SUCCEEDED, waits);
        assertEquals(Optional.of(State.QUEUED), this.activations.find(called).map(Activation::state), "it may be about to start");
        this.scheduler.takeOver(Instant.now());
        this.awaitState(State.LOST, called);
    }

    /* The connections are still open then. No other test of this server makes a call */
    @Test
    void whoWaitsForACallIsAnsweredWhenTheServerStops() throws Exception
    {
        var flow = this.flows.create(Workspace.DEFAULT, "slow", """
            steps:
              one:  { type: flow.text, config: { text: one } }
              slow: { type: flow.slow-down, in: one, config: { each: PT1M } }
              said: { type: flow.collect, in: slow, config: { name: said } }
            """);
        this.endpoints.set(flow, Verb.POST, "said", Format.TEXT, Set.of(), Map.of(), Optional.empty(), true);
        Callable<FailedCall> call = () -> assertThrows(FailedCall.class, () -> this.endpoints.call(flow, Verb.POST, Formats.JSON.createObjectNode()));
        try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
            var waits = callers.submit(call);
            while (!waits.isDone() && this.activations.latest(Filter.of(flow.id()), new Page.Wanted(1, 1)).items().stream().noneMatch(run -> run.state() == State.RUNNING))
                Thread.sleep(20);
            this.scheduler.stoppingSoon(new ShutdownDelayInitiatedEvent());
            assertEquals(Reason.STOPPING, waits.get(10, TimeUnit.SECONDS).reason());
        }
        assertEquals(Reason.STOPPING, call.call().reason(), "nor does a new one start");
    }

    /* The last one: nothing runs on this server after that */
    @Test
    @Order(Integer.MAX_VALUE)
    void aRunThatNeverEndsIsCompleteWhenTheServerStops() throws InterruptedException
    {
        var rings = "steps: { rings: { type: com.acme.doors.rings }, look: { type: flow.sample, in: rings, config: { name: rang } } }";
        var slow = "steps: { one: { type: flow.text, config: { text: one } }, slow: { type: flow.slow-down, in: one, config: { each: PT1M } } }";
        var endless = this.scheduler.ask(this.flows.create(Workspace.DEFAULT, "rings", rings), rings, Map.of()).id();
        var other = this.scheduler.ask(this.flows.create(Workspace.DEFAULT, "never over", slow), slow, Map.of()).id();
        while (!this.scheduler.progress(endless).given().containsKey("look") || !this.scheduler.progress(other).given().containsKey("one"))
            Thread.sleep(20);
        this.scheduler.stopping(new ShutdownEvent());
        this.awaitState(State.SUCCEEDED, endless);
        this.awaitState(State.LOST, other);
    }

    private void awaitState(State state, String id) throws InterruptedException
    {
        long end = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!this.activations.find(id).orElseThrow().state().isOver() && System.nanoTime() < end)
            Thread.sleep(20);
        assertEquals(state, this.activations.find(id).orElseThrow().state(), () -> id + ": " + this.activations.detail(id));
    }

    public static final class AfterAnotherServer implements QuarkusTestProfile
    {
        @Override
        public Map<String, String> getConfigOverrides()
        {
            /* The demo would make what a run needs before it: here, the runs come first */
            return Map.of("playground.history.max-runs", "100", "playground.demo", "false", "playground.endpoints.timeout", "PT1M");
        }

        @Override
        public List<TestResourceEntry> testResources()
        {
            return List.of(new TestResourceEntry(Left.class));
        }
    }

    /** A database where another server worked. */
    public static final class Left implements QuarkusTestResourceLifecycleManager
    {
        private final PostgresqlTest.Server server = new PostgresqlTest.Server();

        @Override
        public Map<String, String> start()
        {
            var settings = this.server.start();
            var url = settings.get("quarkus.datasource.postgresql.jdbc.url");
            var user = settings.get("quarkus.datasource.postgresql.username");
            var password = settings.get("quarkus.datasource.postgresql.password");
            Flyway.configure().dataSource(url, user, password).locations("classpath:db/migration").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var statement = connection.createStatement()) {
                statement.execute("insert into flows (id, name, workspace, version, updated_at) values ('flow', 'flow', 'default', 1, 0)");
                statement.execute("insert into flow_versions (flow, version, yaml, saved_at) values ('flow', 1, '" + YAML + "', 0)");
                for (var id : WAITED)
                    statement.execute(insert(id, Origin.MANUAL, State.QUEUED));
                statement.execute(insert("ran", Origin.SCHEDULED, State.RUNNING));
                statement.execute(insert("called", Origin.CALL, State.QUEUED));
                statement.execute("insert into app_settings (name, value) values ('run-limits', '{\"manual\": 3, \"scheduled\": 4}')");
            }
            catch (SQLException e) {
                throw new IllegalStateException(e);
            }
            return settings;
        }

        private static String insert(String id, Origin origin, State state)
        {
            return "insert into activations (id, flow, yaml, inputs, origin, state, asked_at) values ('" + id + "', 'flow', '" + YAML + "', '{}', '" + origin + "', '" + state + "', 0)";
        }

        @Override
        public void stop()
        {
            this.server.stop();
        }
    }
}
