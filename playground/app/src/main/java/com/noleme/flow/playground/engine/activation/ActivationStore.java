package com.noleme.flow.playground.engine.activation;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.outcome.Outcome;
import com.noleme.flow.playground.engine.activation.value.ValueStore;
import com.noleme.flow.playground.storage.Conditions;
import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The activations, and what they told.
 * <p>
 * Each change of state is one statement that names the state it leaves: a stop and a start that come together can't both win.
 */
@Singleton
public class ActivationStore
{
    private final Database database;
    private final ValueStore values;

    /* What an outcome has values in */
    private static final List<String> KEPT = List.of("results", "samples", "failures");
    private static final String ALL = "select a.*, coalesce(f.title, f.name) as flow_title from activations a join flows f on f.id = a.flow";

    ActivationStore(Database database, ValueStore values)
    {
        this.database = database;
        this.values = values;
    }

    public String ask(String flow, String yaml, String inputs, Origin origin, ZonedDateTime moment)
    {
        var id = UUID.randomUUID().toString();
        this.ask(id, flow, yaml, inputs, origin, moment);
        return id;
    }

    /** @param id a new one, for a run that has to know it before it is written */
    public void ask(String id, String flow, String yaml, String inputs, Origin origin, ZonedDateTime moment)
    {
        this.database.update("insert into activations (id, flow, yaml, inputs, origin, state, asked_at, moment) values (?, ?, ?, ?, ?, 'QUEUED', ?, ?)", id, flow, yaml, inputs, origin.name(), System.currentTimeMillis(), moment.toString());
    }

    /** Empty if the flow runs or waits already. A call doesn't count: one that is called all the time would never have its turn. */
    public Optional<String> askAlone(String flow, String yaml, String inputs, Origin origin, ZonedDateTime moment)
    {
        var id = UUID.randomUUID().toString();
        int asked = this.database.update("""
            insert into activations (id, flow, yaml, inputs, origin, state, asked_at, moment)
            select ?, ?, ?, ?, ?, 'QUEUED', ?, ? where not exists (select 1 from activations where flow = ? and state in ('QUEUED', 'RUNNING') and origin <> 'CALL')
            """, id, flow, yaml, inputs, origin.name(), System.currentTimeMillis(), moment.toString(), flow);
        return asked == 1 ? Optional.of(id) : Optional.empty();
    }

    /** False if it doesn't wait any more, as when it was stopped meanwhile. */
    public boolean start(String id)
    {
        return this.database.update("update activations set state = 'RUNNING', started_at = ? where id = ? and state = 'QUEUED'", System.currentTimeMillis(), id) == 1;
    }

    /** One that waits is over at once. One that runs is only marked: false if there was neither. */
    public boolean askToStop(String id)
    {
        long now = System.currentTimeMillis();
        return this.database.update("update activations set state = 'STOPPED', stop_asked_at = ?, ended_at = ? where id = ? and state = 'QUEUED'", now, now, id) == 1
            || this.database.update("update activations set stop_asked_at = ? where id = ? and state = 'RUNNING'", now, id) == 1;
    }

    /** Its values first: once it is over, they are all there. Nothing changes for one that is over already. */
    public void end(String id, State state, Outcome outcome)
    {
        ObjectNode told = Formats.JSON.valueToTree(outcome.within(this.values.room().bytes()));
        Map<String, JsonNode> values = new LinkedHashMap<>();
        KEPT.forEach(kind -> told.path(kind).properties().forEach(one -> values.put(kind + "/" + one.getKey(), ((ObjectNode) one.getValue()).remove("value"))));
        if (!values.isEmpty())
            this.values.keep(id, values);
        this.database.update("update activations set state = ?, ended_at = ?, outcome = ? where id = ? and state in ('QUEUED', 'RUNNING')", state.name(), System.currentTimeMillis(), told.toString(), id);
    }

    /** Whether a run can be written: the database may be away, or have another writer. */
    public boolean isWritable()
    {
        try {
            this.database.update("update activations set state = state where id = ''");
            return true;
        }
        catch (RuntimeException _) {
            return false;
        }
    }

    /**
     * Those that run, and the calls that wait.
     *
     * @param before when such a call was asked for
     */
    public List<Asked> going(Instant before)
    {
        return this.asked("a.state = 'RUNNING' or a.state = 'QUEUED' and a.origin = 'CALL' and a.asked_at <= ?", before.toEpochMilli());
    }

    /** Nothing follows it any more, and nothing can resume it. False if it is over already. */
    public boolean lose(String id)
    {
        return this.database.update("update activations set state = 'LOST', ended_at = ? where id = ? and state in ('QUEUED', 'RUNNING')", System.currentTimeMillis(), id) == 1;
    }

    /** Those that wait for a place, in the order they were asked for. A call takes none. */
    public List<Asked> queued()
    {
        return this.asked("a.state = 'QUEUED' and a.origin <> 'CALL'");
    }

    private List<Asked> asked(String condition, Object... values)
    {
        return this.database.query(
            "select a.id, a.flow, case when f.version > 0 then f.name end as name, a.yaml, a.inputs, a.origin, a.asked_at, a.moment from activations a join flows f on f.id = a.flow where " + condition + " order by a.asked_at",
            row -> new Asked(row.getString("id"), row.getString("flow"), Optional.ofNullable(row.getString("name")), row.getString("yaml"), row.getString("inputs"), Origin.valueOf(row.getString("origin")), moment(row)),
            values
        );
    }

    public Optional<Activation> find(String id)
    {
        return this.database.query(ALL + " where a.id = ?", ActivationStore::activation, id).stream().findFirst();
    }

    public Optional<Activation.Detail> detail(String id)
    {
        return this.database.query(ALL + " where a.id = ?", row -> new Activation.Detail(
            activation(row),
            row.getString("yaml"),
            Optional.ofNullable(row.getString("outcome")).map(Formats.JSON::readTree)
        ), id).stream().findFirst().map(this::withValues);
    }

    private Activation.Detail withValues(Activation.Detail run)
    {
        if (run.outcome().isPresent())
            this.values.find(run.activation().id()).forEach((name, value) -> {
                int slash = name.indexOf('/');
                if (run.outcome().get().path(name.substring(0, slash)).path(name.substring(slash + 1)) instanceof ObjectNode kept)
                    kept.set("value", value);
            });
        return run;
    }

    /** At most one for each flow. */
    public List<Activation> lastOfEachFlow()
    {
        return this.database.query(ALL + " where not exists (select 1 from activations b where b.flow = a.flow and (b.asked_at > a.asked_at or (b.asked_at = a.asked_at and b.id > a.id)))", ActivationStore::activation);
    }

    /** The latest first. */
    public Page<Activation> latest(Filter filter, Page.Wanted wanted)
    {
        return this.some(filter, Sort.STARTED, Page.Order.DESC, wanted);
    }

    /** Those of a same flow stay the latest first when they are sorted by flow. */
    public Page<Activation> some(Filter filter, Sort sort, Page.Order order, Page.Wanted wanted)
    {
        var sorted = switch (sort) {
            case FLOW -> "lower(coalesce(f.title, f.name)) " + order + ", a.asked_at desc, a.id desc";
            case STARTED -> "a.asked_at " + order + ", a.id " + order;
        };
        long now = System.currentTimeMillis();
        var conditions = new Conditions()
            .and("f.workspace = ?", filter.workspace(), id -> id)
            .and("a.flow = ?", filter.flow(), id -> id)
            .and("a.state = ?", filter.state(), State::name)
            .and("a.asked_at >= ?", filter.within(), within -> now - within.toMillis())
        ;
        filter.lasted().ifPresent(lasted -> conditions.and("coalesce(a.ended_at, ?) - a.started_at >= ?", now, lasted.toMillis()));
        return new Page<>(
            this.database.query(ALL + conditions.where() + " order by " + sorted + " limit ? offset ?", ActivationStore::activation, conditions.values(wanted.size(), wanted.before())),
            this.database.query("select count(*) as total from activations a join flows f on f.id = a.flow" + conditions.where(), row -> row.getInt("total"), conditions.values()).getFirst()
        );
    }

    /** Those that run or wait, the latest first. */
    public List<Activation> active(String flow)
    {
        return this.database.query(ALL + " where a.flow = ? and a.state in ('QUEUED', 'RUNNING') order by a.asked_at desc", ActivationStore::activation, flow);
    }

    /** Where there are more than that. */
    public List<Alike> beyond(int most)
    {
        return this.database.query("select flow, origin from activations group by flow, origin having count(*) > ?", row -> new Alike(row.getString("flow"), row.getString("origin")), most);
    }

    /**
     * Forgets those before the latest ones, if they are over.
     *
     * @param batch how many at once
     * @return how many it forgot
     */
    public int keepLatest(Alike runs, int most, int batch)
    {
        var forgotten = this.database.query("""
            delete from activations
            where id in (select id from activations where flow = ? and origin = ? order by asked_at desc limit ? offset ?)
              and state not in ('QUEUED', 'RUNNING')
            returning id
            """, row -> row.getString("id"), runs.flow(), runs.origin(), batch, most);
        this.values.forget(forgotten);
        return forgotten.size();
    }

    /** Again changes nothing: a database that goes away may have written it without saying so. */
    public void tell(String id, long seq, String content)
    {
        this.database.update("insert into activation_news (activation, seq, content) values (?, ?, ?) on conflict (activation, seq) do nothing", id, seq, content);
    }

    public List<News> newsAfter(String id, long seq)
    {
        return this.database.query("select seq, content from activation_news where activation = ? and seq > ? order by seq", row -> new News(row.getLong("seq"), row.getString("content")), id, seq);
    }

    private static Activation activation(ResultSet row) throws SQLException
    {
        return new Activation(
            row.getString("id"),
            row.getString("flow"),
            row.getString("flow_title"),
            Formats.JSON.readValue(row.getString("inputs"), new TypeReference<>() {}),
            Origin.valueOf(row.getString("origin")),
            State.valueOf(row.getString("state")),
            Instant.ofEpochMilli(row.getLong("asked_at")),
            time(row, "started_at"),
            time(row, "stop_asked_at"),
            time(row, "ended_at")
        );
    }

    private static ZonedDateTime moment(ResultSet row) throws SQLException
    {
        var moment = row.getString("moment");
        return moment == null ? Instant.ofEpochMilli(row.getLong("asked_at")).atZone(ZoneId.systemDefault()) : ZonedDateTime.parse(moment);
    }

    private static Optional<Instant> time(ResultSet row, String column) throws SQLException
    {
        long millis = row.getLong(column);
        return row.wasNull() ? Optional.empty() : Optional.of(Instant.ofEpochMilli(millis));
    }

    /** By the name of their flow, or by when they were asked for. */
    public enum Sort { FLOW, STARTED }

    /**
     * What someone looks for. A part that is empty lets all of them through.
     *
     * @param workspace of the flow
     * @param within how long ago it was asked for, at most
     * @param lasted for how long it ran, at least. One that still runs has lasted until now
     */
    public record Filter(Optional<String> workspace, Optional<String> flow, Optional<State> state, Optional<Duration> within, Optional<Duration> lasted)
    {
        public static Filter of(String flow)
        {
            return new Filter(Optional.empty(), Optional.of(flow), Optional.empty(), Optional.empty(), Optional.empty());
        }
    }

    /**
     * @param name that of the flow. Empty if it was never saved
     * @param inputs in JSON
     * @param moment when it was for, which may be long before it starts
     */
    public record Asked(String id, String flow, Optional<String> name, String yaml, String inputs, Origin origin, ZonedDateTime moment) {}

    /**
     * @param content in JSON
     */
    public record News(long seq, String content) {}

    /** Those of a flow that have the same origin. They are counted apart: many calls don't hide the last turns of a schedule. */
    public record Alike(String flow, String origin) {}
}
