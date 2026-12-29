package com.noleme.flow.playground.engine.workspace;

import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * A connection that a flow can use.
 *
 * @param problems whether or not a step uses it. Those of its settings only: a run tells if nobody answers there
 */
public record Reachable(String name, String type, ObjectNode config, Scope scope, List<Problem> problems)
{
    /** Whose it is. One hides those of the same name after it. */
    public enum Scope { FLOW, WORKSPACE, EVERYWHERE, PROVISIONED }
}
