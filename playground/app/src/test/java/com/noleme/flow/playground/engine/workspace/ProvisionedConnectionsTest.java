package com.noleme.flow.playground.engine.workspace;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition.Connection;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.graph.FlowTypes;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.smallrye.config.source.yaml.YamlConfigSource;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProvisionedConnectionsTest
{
    /** Those that the application comes with, and those that a developer copies. */
    @Test
    void theOnesOfTheServicesCanBeUsed() throws Exception
    {
        var config = new SmallRyeConfigBuilder().addDefaultInterceptors().withMapping(ProvisionedConnections.class).withValidateUnknown(false);
        for (var file : List.of("application.yaml", "application-dev.yaml.dist"))
            config.withSources(new YamlConfigSource(Path.of("src/main/resources", file).toUri().toURL()));
        var connections = config.build().getConfigMapping(ProvisionedConnections.class).all();
        var types = new FlowTypes(FlowModule.all());

        assertEquals(Set.of("store", "backup", "shop", "events", "folder", "wikidata"), connections.keySet());
        connections.values().forEach(connection -> assertEquals(List.of(), types.check(connection)));
        assertEquals("LOCAL_PASSWORD", connections.get("shop").config().at("/password/secret").asString());
    }

    @Test
    void aConnectionIsReadFromItsProperties()
    {
        var connections = of(Map.of(
            "playground.connections.lake.type", "s3",
            "playground.connections.lake.config.region", "eu-west-3",
            "playground.connections.\"my.shop\".type", "jdbc",
            "playground.connections.\"my.shop\".config.url", "jdbc:sqlite:shop.db",
            "playground.connections.\"my.shop\".config.maxConnections", "5",
            "playground.other", "not one"
        ));

        assertEquals(new Connection("s3", Formats.JSON.createObjectNode().put("region", "eu-west-3")), connections.get("lake"));
        assertEquals(Set.of("lake", "my.shop"), connections.keySet());
        assertEquals(List.of(), new FlowTypes(FlowModule.all()).check(connections.get("my.shop")));
        assertEquals(Map.of(), of(Map.of()));
    }

    @Test
    void itsSettingsCanBeLists()
    {
        var agent = of(Map.of(
            "playground.connections.reader.type", "agent",
            "playground.connections.reader.config.model.provider", "ANTHROPIC",
            "playground.connections.reader.config.model.name", "claude-opus-5-6",
            "playground.connections.reader.config.model.key.secret", "KEY",
            "playground.connections.reader.config.model.web", "true",
            "playground.connections.reader.config.model.sites[1]", "example.com",
            "playground.connections.reader.config.model.sites[0]", "example.org",
            "playground.connections.reader.config.servers[0].name", "tickets",
            "playground.connections.reader.config.servers[0].address", "https://tickets.example.org/mcp",
            "playground.connections.reader.config.servers[0].tools[0]", "search"
        )).get("reader");

        assertEquals("[\"example.org\",\"example.com\"]", agent.config().at("/model/sites").toString());
        assertEquals("[{\"address\":\"https://tickets.example.org/mcp\",\"name\":\"tickets\",\"tools\":[\"search\"]}]", agent.config().path("servers").toString());
        assertEquals(List.of(), new FlowTypes(FlowModule.all()).check(agent));
    }

    private static Map<String, Connection> of(Map<String, String> properties)
    {
        return new SmallRyeConfigBuilder()
            .withSources(new PropertiesConfigSource(properties, "test", 100))
            .withMapping(ProvisionedConnections.class)
            .withValidateUnknown(false)
            .build()
            .getConfigMapping(ProvisionedConnections.class)
            .all();
    }
}
