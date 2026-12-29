package com.noleme.flow.playground.engine.workspace;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.noleme.flow.connect.module.definition.FlowDefinition;

/**
 * Where flows are, with the connections that they share. Those of the default one are for the flows of all workspaces.
 *
 * @param id made from its first name, and never changes: it is in the address of its pages
 * @param version starts at 1, and goes up at each save
 * @param yaml its connections, as a flow has them
 * @param flows how many it has
 * @param isDemo whether whoever signs in may open it, and run what is there
 */
public record Workspace(String id, String name, String description, Badge badge, long version, String yaml, int flows, boolean isDemo)
{
    /** It always exists. */
    public static final String DEFAULT = "default";

    /** How many it has of its own, without those of the default one. */
    @JsonProperty
    public int connections()
    {
        return FlowDefinition.ofYaml(this.yaml).connections().size();
    }
}
