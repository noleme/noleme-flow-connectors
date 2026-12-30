package com.noleme.flow.playground.engine.workspace;

import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * The workspaces. The migration makes the default one.
 */
@Singleton
public class WorkspaceStore
{
    private final Database database;
    private final ProvisionedWorkspaces provisioned;

    private static final String ALL = "select w.*, (select count(*) from flows f where f.workspace = w.id) as flows from workspaces w";

    WorkspaceStore(Database database, ProvisionedWorkspaces provisioned)
    {
        this.database = database;
        this.provisioned = provisioned;
    }

    /** The default one first, then by name. */
    public List<Workspace> all()
    {
        return this.database.query(ALL + " order by case when w.id = ? then 0 else 1 end, w.name, w.id", this::workspace, Workspace.DEFAULT);
    }

    public Optional<Workspace> find(String id)
    {
        return this.database.query(ALL + " where w.id = ?", this::workspace, id).stream().findFirst();
    }

    /** The ids of those that everyone may open. */
    public List<String> demos()
    {
        return this.database.query("select id from workspaces where is_demo = 1", row -> row.getString("id")).stream().filter(this.provisioned::isForEveryone).toList();
    }

    /**
     * Empty if there is already one with that id.
     *
     * @param isProvisioned whether the configuration describes it, which then tells who may open it. One that someone made stays theirs, whatever its id
     */
    public Optional<Workspace> create(String id, String name, String description, Badge badge, String yaml, boolean isProvisioned)
    {
        return this.database.update("insert into workspaces (id, name, description, badge, version, yaml, is_demo) values (?, ?, ?, ?, 1, ?, ?) on conflict (id) do nothing", id, name, description, badge.told(), yaml, isProvisioned ? 1L : 0L) == 0
            ? Optional.empty()
            : this.find(id);
    }

    /** Empty if it isn't at that version, or isn't there. */
    public Optional<Workspace> save(String id, long edited, String name, String description, Badge badge, String yaml)
    {
        return this.database.update("update workspaces set version = version + 1, name = ?, description = ?, badge = ?, yaml = ? where id = ? and version = ?", name, description, badge.told(), yaml, id, edited) == 0
            ? Optional.empty()
            : this.find(id);
    }

    /** False if it isn't there, if it still has flows, or if it is the default one. */
    public boolean delete(String id)
    {
        return this.database.update("delete from workspaces where id = ? and id <> ? and not exists (select 1 from flows where workspace = ?)", id, Workspace.DEFAULT, id) == 1;
    }

    private Workspace workspace(ResultSet row) throws SQLException
    {
        return new Workspace(row.getString("id"), row.getString("name"), row.getString("description"), new Badge(row.getString("badge")), row.getLong("version"), row.getString("yaml"), row.getInt("flows"), row.getLong("is_demo") == 1 && this.provisioned.isForEveryone(row.getString("id")));
    }
}
