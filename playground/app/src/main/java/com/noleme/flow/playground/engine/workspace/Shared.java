package com.noleme.flow.playground.engine.workspace;

import com.noleme.flow.connect.module.definition.FlowDefinition.Connection;
import com.noleme.flow.playground.engine.workspace.Reachable.Scope;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The connections that the flows of a workspace share.
 *
 * @param provisioned those that the application is started with
 * @param everywhere those of the default workspace, which hide them. All workspaces have both
 * @param own its own ones, which hide others of the same name. None for the default workspace: they are everywhere
 */
public record Shared(Map<String, Connection> provisioned, Map<String, Connection> everywhere, Map<String, Connection> own)
{
    /** What the flows of the workspace can use. */
    public Map<String, Connection> all()
    {
        return over(this.ofAll(), this.own);
    }

    /** What the flows of any workspace can use. */
    public Map<String, Connection> ofAll()
    {
        return over(this.provisioned, this.everywhere);
    }

    public Scope scopeOf(String connection)
    {
        return this.own.containsKey(connection) ? Scope.WORKSPACE : this.everywhere.containsKey(connection) ? Scope.EVERYWHERE : Scope.PROVISIONED;
    }

    private static Map<String, Connection> over(Map<String, Connection> some, Map<String, Connection> others)
    {
        var all = new LinkedHashMap<>(some);
        all.putAll(others);
        return Collections.unmodifiableMap(all);
    }
}
