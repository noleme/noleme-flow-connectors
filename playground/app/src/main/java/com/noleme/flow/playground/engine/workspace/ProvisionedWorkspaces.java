package com.noleme.flow.playground.engine.workspace;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithParentName;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The workspaces that the configuration describes, by id. A start makes those that aren't there, with their flows.
 */
@ConfigMapping(prefix = "playground.workspaces")
public interface ProvisionedWorkspaces
{
    @WithParentName
    Map<String, Provisioned> all();

    /** Whether whoever signs in may open the one that was made from this. */
    default boolean isForEveryone(String id)
    {
        var one = this.all().get(id);
        return one != null && one.enabled() && one.everyone();
    }

    interface Provisioned
    {
        @WithDefault("true")
        boolean enabled();

        /** Whether whoever signs in may open it, and run its flows. Otherwise, it's like any other. */
        @WithDefault("false")
        boolean everyone();

        String name();

        Optional<String> description();

        /** One or two letters, or the name of a pictogram, then maybe a color, as in {@code truck:teal}. By default, the letters of its name. */
        Optional<String> badge();

        /** The YAML file of the connections that only it has, as a flow writes them. */
        Optional<String> connections();

        /** The YAML file of each. A flow has the name of its file, and one that others use comes before them. */
        List<String> flows();
    }
}
