package com.noleme.flow.playground.engine.flow;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.Page;
import com.noleme.flow.playground.engine.activation.value.ValueStore;
import com.noleme.flow.playground.engine.flow.SavedFlow.Place;
import com.noleme.flow.playground.engine.flow.SavedFlow.Version;
import com.noleme.flow.playground.engine.workspace.Workspace;
import com.noleme.flow.playground.storage.Conditions;
import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;
import tools.jackson.core.type.TypeReference;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The flows, and all their versions.
 */
@Singleton
public class FlowStore
{
    private final Database database;
    private final ValueStore values;

    /** What runs a flow, besides someone in the page. {@code PAUSED} is for either that is off, and {@code NONE} for a flow without any. */
    public enum Trigger { SCHEDULE, API, PAUSED, NONE }

    /** {@code LAST_RUN} is when it was asked for. */
    public enum Sort { NAME, SAVED, LAST_RUN }

    /**
     * What someone looks for. A part that is empty lets all of them through.
     *
     * @param name a part of its title or of its name, in any case
     */
    public record Filter(Optional<String> name, Optional<Trigger> trigger) {}

    private static final String LATEST = "select f.id, f.name, coalesce(f.title, f.name) as title, f.workspace, f.version, f.updated_at, f.layout, v.yaml from flows f join flow_versions v on v.flow = f.id and v.version = f.version";

    FlowStore(Database database, ValueStore values)
    {
        this.database = database;
        this.values = values;
    }

    public List<SavedFlow> all()
    {
        return this.database.query(LATEST + " order by coalesce(f.title, f.name)", FlowStore::flow);
    }

    /** Those that a flow of a workspace can use: its own, and those of the default one. They have a name. */
    public List<SavedFlow> usableIn(String workspace)
    {
        return this.database.query(LATEST + " where f.version > 0 and f.workspace in (?, ?) order by coalesce(f.title, f.name)", FlowStore::flow, workspace, Workspace.DEFAULT);
    }

    /** Those of {@link #usableIn} and of the workspaces that they are in, by their ids: a flow of the workspace is made from nothing else. */
    public Map<String, Long> versionsFor(String workspace)
    {
        return this.database.query("select id, version from flows where version > 0 and workspace in (?, ?) union all select id, version from workspaces where id in (?, ?)",
            row -> Map.entry(row.getString("id"), row.getLong("version")), workspace, Workspace.DEFAULT, workspace, Workspace.DEFAULT
        ).stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Those that never ran come last in both orders. */
    public Page<SavedFlow> in(String workspace, Filter filter, Sort sort, Page.Order order, Page.Wanted wanted)
    {
        var conditions = new Conditions().and("f.workspace = ?", workspace);
        filter.name().map(Conditions::containing).ifPresent(name -> conditions.and("(lower(coalesce(f.title, f.name)) like ? escape '!' or f.version > 0 and lower(f.name) like ? escape '!')", name, name));
        filter.trigger().map(FlowStore::condition).ifPresent(conditions::and);
        return new Page<>(
            this.database.query(LATEST + conditions.where() + " order by " + column(sort) + " " + order + " nulls last, lower(coalesce(f.title, f.name)), f.id limit ? offset ?", FlowStore::flow, conditions.values(wanted.size(), wanted.before())),
            this.database.query("select count(*) as total from flows f" + conditions.where(), row -> row.getInt("total"), conditions.values()).getFirst()
        );
    }

    private static String column(Sort sort)
    {
        return switch (sort) {
            case NAME -> "lower(coalesce(f.title, f.name))";
            case SAVED -> "f.updated_at";
            case LAST_RUN -> "(select max(a.asked_at) from activations a where a.flow = f.id)";
        };
    }

    private static String condition(Trigger trigger)
    {
        return switch (trigger) {
            case SCHEDULE -> "f.id in (select flow from schedules where is_on = 1)";
            case API -> "f.id in (select flow from endpoints where is_on = 1)";
            case PAUSED -> "f.id in (select flow from schedules where is_on = 0 union select flow from endpoints where is_on = 0)";
            case NONE -> "f.id not in (select flow from schedules union select flow from endpoints)";
        };
    }

    /** By its name, which is one of a kind among all workspaces. */
    public Optional<SavedFlow> named(String name)
    {
        return this.database.query(LATEST + " where f.version > 0 and f.name = ?", FlowStore::flow, name).stream().findFirst();
    }

    public Optional<SavedFlow> find(String id)
    {
        return this.database.query(LATEST + " where f.id = ?", FlowStore::flow, id).stream().findFirst();
    }

    /** The latest first. */
    public List<Version> versions(String id)
    {
        return this.database.query("select version, saved_at from flow_versions where flow = ? and version > 0 order by version desc", row -> new Version(row.getLong("version"), Instant.ofEpochMilli(row.getLong("saved_at"))), id);
    }

    public Optional<String> text(String id, long version)
    {
        return this.database.query("select yaml from flow_versions where flow = ? and version = ?", row -> row.getString("yaml"), id, version).stream().findFirst();
    }

    /** Empty if there is already a flow of that name. */
    @Transactional
    public Optional<SavedFlow> create(String workspace, String name, String yaml)
    {
        var flow = new SavedFlow(UUID.randomUUID().toString(), Optional.of(name), name, workspace, 1, yaml, now(), Map.of());
        if (this.database.update("insert into flows (id, name, workspace, version, updated_at) values (?, ?, ?, 1, ?) on conflict (name) do nothing", flow.id(), name, workspace, flow.updatedAt().toEpochMilli()) == 0)
            return Optional.empty();
        this.addVersion(flow.id(), 1, yaml, flow.updatedAt());
        return Optional.of(flow);
    }

    /** One without a name, which has its id instead: every row has a name of its own. */
    @Transactional
    public SavedFlow open(String workspace, String title, String yaml)
    {
        var flow = new SavedFlow(UUID.randomUUID().toString(), Optional.empty(), title, workspace, 0, yaml, now(), Map.of());
        this.database.update("insert into flows (id, name, title, workspace, version, updated_at) values (?, ?, ?, ?, 0, ?)", flow.id(), flow.id(), title, workspace, flow.updatedAt().toEpochMilli());
        this.addVersion(flow.id(), 0, yaml, flow.updatedAt());
        return flow;
    }

    /** The first save of one without a name. Empty if it has one, if it isn't there, or if another has that name. */
    @Transactional
    public Optional<SavedFlow> name(String id, String name, String yaml)
    {
        var at = now();
        if (this.database.update("update flows set name = ?, title = null, version = 1, updated_at = ? where id = ? and version = 0 and not exists (select 1 from flows other where other.name = ?)", name, at.toEpochMilli(), id, name) == 0)
            return Optional.empty();
        this.database.update("delete from flow_versions where flow = ?", id);
        this.addVersion(id, 1, yaml, at);
        return this.find(id);
    }

    /**
     * Empty if the flow isn't at that version, or isn't there.
     *
     * @param edited the version that the new text was made from
     */
    @Transactional
    public Optional<SavedFlow> save(String id, long edited, String yaml)
    {
        var at = now();
        if (this.database.update("update flows set version = version + 1, updated_at = ? where id = ? and version = ?", at.toEpochMilli(), id, edited) == 0)
            return Optional.empty();
        this.addVersion(id, edited + 1, yaml, at);
        return this.find(id);
    }

    /** False if the flow isn't there. */
    public boolean rename(String id, String title)
    {
        return this.database.update("update flows set title = ? where id = ?", title, id) == 1;
    }

    /** False if the flow isn't there. */
    public boolean arrange(String id, Map<String, Place> layout)
    {
        return this.database.update("update flows set layout = ? where id = ?", Formats.JSON.writeValueAsString(layout), id) == 1;
    }

    /** False if the flow isn't there. */
    public boolean move(String id, String workspace)
    {
        return this.database.update("update flows set workspace = ? where id = ?", workspace, id) == 1;
    }

    /** False if it isn't there, or if one of its activations isn't over. */
    public boolean delete(String id)
    {
        var runs = this.database.query("select id from activations where flow = ?", row -> row.getString("id"), id);
        if (this.database.update("delete from flows where id = ? and not exists (select 1 from activations where flow = ? and state in ('QUEUED', 'RUNNING'))", id, id) == 0)
            return false;
        this.values.forget(runs);
        return true;
    }

    private void addVersion(String flow, long version, String yaml, Instant at)
    {
        this.database.update("insert into flow_versions (flow, version, yaml, saved_at) values (?, ?, ?, ?)", flow, version, yaml, at.toEpochMilli());
    }

    private static SavedFlow flow(ResultSet row) throws SQLException
    {
        return new SavedFlow(
            row.getString("id"),
            row.getLong("version") == 0 ? Optional.empty() : Optional.of(row.getString("name")),
            row.getString("title"),
            row.getString("workspace"),
            row.getLong("version"),
            row.getString("yaml"),
            Instant.ofEpochMilli(row.getLong("updated_at")),
            Formats.JSON.readValue(row.getString("layout"), new TypeReference<>() {})
        );
    }

    /* As it is read back: both databases keep milliseconds */
    private static Instant now()
    {
        return Instant.ofEpochMilli(System.currentTimeMillis());
    }
}
