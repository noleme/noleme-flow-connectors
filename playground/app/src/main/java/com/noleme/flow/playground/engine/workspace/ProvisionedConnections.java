package com.noleme.flow.playground.engine.workspace;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.FlowDefinition.Connection;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.config.ConfigTree;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithParentName;

import java.util.Map;

/**
 * The connections that the configuration describes, by name. Each has a type and a config, as in a flow.
 */
@ConfigMapping(prefix = "playground.connections")
public interface ProvisionedConnections
{
    /** All that they have, such as {@code store.config.endpoint}. */
    @WithParentName
    Map<String, String> settings();

    /** @throws com.noleme.flow.connect.module.definition.InvalidFlow if one can't be read. What is wrong with its settings is told where it's shown */
    default Map<String, Connection> all()
    {
        var text = Formats.JSON.createObjectNode();
        text.set("connections", ConfigTree.of(this.settings()));
        return FlowDefinition.ofYaml(text.toString()).connections();
    }
}
