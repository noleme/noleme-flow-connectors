package com.noleme.flow.playground.engine.activation;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.playground.TestProperties;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Asked;
import com.noleme.flow.playground.engine.activation.Run.Ready;
import com.noleme.flow.playground.engine.activation.Run.Reason;
import com.noleme.flow.playground.engine.activation.Run.Stores;
import com.noleme.flow.playground.engine.activation.Run.Work;
import com.noleme.flow.playground.engine.activation.outcome.Outcome;
import com.noleme.flow.playground.engine.activation.value.SqlValueStore;
import com.noleme.flow.playground.engine.activation.value.ValueStore;
import com.noleme.flow.playground.engine.activation.value.ValueStore.Room;
import com.noleme.flow.playground.engine.measure.store.SqlMeasureStore;
import com.noleme.flow.playground.storage.Database;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;
import tools.jackson.databind.JsonNode;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What becomes of a run when the database goes away, and comes back.
 */
class RunTest
{
    @TempDir Path folder;

    private final AtomicBoolean isAway = new AtomicBoolean();
    private Database database;
    private ActivationStore activations;

    private static final Room ROOM = new Room(100, 100, 100_000);
    private static final FlowTypes TYPES = new FlowTypes(FlowModule.all());
    /* Ten orders a second, for each of which it reads a field that isn't there: the log has a line of it */
    private static final String ORDERS = """
        steps:
          how-many: { type: flow.input-number, config: { key: orders } }
          orders:   { type: shop.make-orders, in: how-many }
          slowly:   { type: flow.slow-down, in: orders, config: { each: PT0.1S } }
          told:     { type: flow.field, in: slowly, config: { field: nope }, nonFatal: true }
          kept:     { type: flow.collect-all, in: slowly, config: { name: orders } }
        """;

    private static final String RINGS = """
        steps:
          rings:    { type: com.acme.doors.rings }
          slowly:   { type: flow.slow-down, in: rings, config: { each: %s } }
          answered: { type: flow.collect-all, in: slowly, config: { name: answered } }
        """;

    @BeforeEach
    void makeTheDatabase()
    {
        var source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + this.folder.resolve("runs.db"));
        source.setEnforceForeignKeys(true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        this.database = new Database(Database.Kind.SQLITE, this.awayAtTimes(source));
        this.activations = new ActivationStore(this.database, new SqlValueStore(this.database, ROOM));
        this.database.update("insert into flows (id, name, version, updated_at) values ('orders', 'orders', 1, 0)");
    }

    @Test
    void aRunEndsAsItShouldAfterTheDatabaseWasAway() throws Exception
    {
        var run = this.run(this.activations, 10, Duration.ofMinutes(1));
        var follower = Thread.ofVirtual().start(run::follow);
        this.await(() -> !this.activations.newsAfter(run.id(), 0).isEmpty());
        this.isAway.set(true);
        /* Whoever waits for the result has it before it's written */
        assertEquals(State.SUCCEEDED, run.within(Duration.ofSeconds(20)).orElseThrow().state());
        assertTrue(follower.isAlive());
        this.isAway.set(false);
        assertEquals(State.RUNNING, this.stateOf(run));

        assertTrue(follower.join(Duration.ofSeconds(20)));
        var detail = this.activations.detail(run.id()).orElseThrow();
        assertEquals(State.SUCCEEDED, detail.activation().state());
        assertEquals(10, detail.outcome().orElseThrow().at("/results/orders/value").size());
        var told = this.toldBy(run);
        assertEquals(10, told.split("\"step\":\"told\"", -1).length - 1, told);
    }

    @Test
    void aRunStartsOnceTheDatabaseIsBack() throws Exception
    {
        var run = this.run(this.activations, 1, Duration.ofMinutes(1));
        this.isAway.set(true);
        var follower = Thread.ofVirtual().start(run::follow);
        assertFalse(follower.join(Duration.ofMillis(300)));
        this.isAway.set(false);
        assertEquals(State.QUEUED, this.stateOf(run));
        assertTrue(follower.join(Duration.ofSeconds(20)));
        assertEquals(State.SUCCEEDED, this.stateOf(run));
    }

    /* The database answers, and refuses them each time */
    @Test
    void aRunWhoseValuesAreRefusedHasFailed() throws Exception
    {
        var run = this.run(new ActivationStore(this.database, new RefusesAll()), 1, Duration.ofMinutes(1));
        run.follow();
        var detail = this.activations.detail(run.id()).orElseThrow();
        assertEquals(State.FAILED, detail.activation().state());
        assertEquals("What it did can't be written: too large", detail.outcome().orElseThrow().at("/problems/0/message").asString());
    }

    @Test
    void theEndOfARunIsWrittenOnce() throws Exception
    {
        var run = this.run(this.activations, 1, Duration.ofMinutes(1));
        run.follow();
        this.activations.end(run.id(), State.FAILED, Outcome.NONE);
        assertFalse(this.activations.lose(run.id()));
        assertEquals(State.SUCCEEDED, this.stateOf(run));
    }

    @Test
    void whyARunStoppedIsTold() throws Exception
    {
        var tooLong = this.run(this.activations, 50, Duration.ofMillis(200));
        tooLong.follow();
        assertEquals(State.FAILED, this.stateOf(tooLong));
        assertEquals("It ran for more than 0.2s, the most that a run can take here", this.outcomeOf(tooLong).at("/problems/0/message").asString());

        var asked = this.run(this.activations, 50, Duration.ofMinutes(1));
        var follower = Thread.ofVirtual().start(asked::follow);
        this.await(() -> this.stateOf(asked) == State.RUNNING);
        asked.stop(Reason.ASKED);
        asked.stop(Reason.SERVER);
        assertTrue(follower.join(Duration.ofSeconds(20)));
        assertEquals(State.STOPPED, this.stateOf(asked));

        /* Before it starts: the flow doesn't */
        var early = this.run(this.activations, 1, Duration.ofMinutes(1));
        early.stop(Reason.SERVER);
        early.follow();
        assertEquals(State.LOST, this.stateOf(early));
        assertEquals(0, this.activations.newsAfter(early.id(), 0).size());
    }

    @Test
    void whatNeverEndsCompletesWhatItTook() throws Exception
    {
        var run = this.run(this.activations, RINGS.formatted("PT0.2S"), Map.of(), Duration.ofMinutes(1));
        assertFalse(run.isEndless(), "nobody knows yet");
        var follower = Thread.ofVirtual().start(run::follow);
        this.await(() -> run.log().progress().given().containsKey("slowly"));
        assertTrue(run.isEndless());
        run.log().pace("rings", Pace.WAIT);
        run.end(Reason.ASKED);
        assertTrue(follower.join(Duration.ofSeconds(20)));

        assertEquals(State.SUCCEEDED, this.stateOf(run));
        int rang = run.log().progress().given().get("rings").values().iterator().next();
        assertEquals(rang, this.outcomeOf(run).at("/results/answered/value").size());
        assertTrue(this.toldBy(run).contains("Someone stopped this run: it completes what it already took"), this.toldBy(run));
        assertFalse(run.log().pace("rings", Pace.WAIT), "nobody can hold it back any more");
    }

    @Test
    void whatTakesTooLongToEndIsCut() throws Exception
    {
        var run = this.run(this.activations, RINGS.formatted("PT1M"), Map.of(), Duration.ofMinutes(1));
        var follower = Thread.ofVirtual().start(run::follow);
        this.await(() -> run.log().progress().given().containsKey("rings"));
        run.end(Reason.ASKED);
        assertFalse(follower.join(Duration.ofMillis(300)));
        run.stop(Reason.ASKED);
        assertTrue(follower.join(Duration.ofSeconds(20)));
        assertEquals(State.STOPPED, this.stateOf(run));

        /* It has nothing to complete */
        var early = this.run(this.activations, RINGS.formatted("PT1M"), Map.of(), Duration.ofMinutes(1));
        early.end(Reason.CHANGED);
        early.follow();
        assertEquals(State.STOPPED, this.stateOf(early));
    }

    private Run run(ActivationStore store, int orders, Duration longest)
    {
        return this.run(store, ORDERS, Map.of("orders", String.valueOf(orders)), longest);
    }

    private Run run(ActivationStore store, String yaml, Map<String, String> inputs, Duration longest)
    {
        var id = store.ask("orders", yaml, "{}", Origin.MANUAL, ZonedDateTime.now());
        var flow = TYPES.check(FlowDefinition.ofYaml(yaml)).forRun(inputs);
        assertEquals(List.of(), flow.problems());
        var work = new Work(new Asked(id, "orders", Optional.empty(), yaml, "{}", Origin.MANUAL, ZonedDateTime.now()), () -> {
            var connections = flow.connect(_ -> Optional.empty());
            return new Ready(flow, connections, connections);
        }, Optional.of(longest));
        return new Run(work, new Stores(store, new SqlMeasureStore(this.database)), ROOM, TestProperties.of(SchedulerProperties.class), TestProperties.of(HistoryProperties.class), _ -> {});
    }

    private State stateOf(Run run)
    {
        return this.activations.find(run.id()).orElseThrow().state();
    }

    private String toldBy(Run run)
    {
        return this.activations.newsAfter(run.id(), 0).stream().map(ActivationStore.News::content).collect(Collectors.joining());
    }

    private JsonNode outcomeOf(Run run)
    {
        return this.activations.detail(run.id()).flatMap(Activation.Detail::outcome).orElseThrow();
    }

    private void await(BooleanSupplier isThere) throws InterruptedException
    {
        long end = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!isThere.getAsBoolean())
        {
            assertTrue(System.nanoTime() < end, "It takes too long");
            Thread.sleep(20);
        }
    }

    /** Gives no connection while it is away, as a server that starts again. */
    private DataSource awayAtTimes(DataSource source)
    {
        return (DataSource) Proxy.newProxyInstance(RunTest.class.getClassLoader(), new Class<?>[] { DataSource.class }, (_, method, arguments) -> {
            if (this.isAway.get())
                throw new SQLException("The connection is refused");
            try {
                return method.invoke(source, arguments);
            }
            catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    /** A place that takes no value, whatever its size. */
    private static final class RefusesAll implements ValueStore
    {
        @Override
        public Room room()
        {
            return ROOM;
        }

        @Override
        public void keep(String activation, Map<String, JsonNode> values)
        {
            throw new IllegalArgumentException("too large");
        }

        @Override
        public Map<String, JsonNode> find(String activation)
        {
            return Map.of();
        }

        @Override
        public void forget(Collection<String> activations) {}
    }
}
