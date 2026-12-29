package com.noleme.flow.connect.agent;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.agent.provider.Provider;
import com.noleme.flow.connect.agent.tool.AgentServer;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A model and the MCP servers that agents can use with it, with the names of the secrets rather than their values.
 */
public record AgentApi(
    @JsonPropertyDescription("The model that answers, and who serves it") Provider model,
    @JsonPropertyDescription("MCP servers that agents can use. Each step names the ones that it needs") Optional<List<Server>> servers
)
{
    public record Server(
        @JsonPropertyDescription("The name that steps use, in letters, digits, `-` and `_`") String name,
        @JsonPropertyDescription("The address of the server, for the *Streamable HTTP* transport of MCP") URI address,
        @JsonPropertyDescription("Sent to the server as a bearer token") Optional<Secret> token,
        @JsonPropertyDescription("The only tools of the server that agents can use. By default, all of them") Optional<List<String>> tools,
        @JsonPropertyDescription("The time limit for each call to the server") @JsonProperty(defaultValue = "PT10M") Duration timeout
    )
    {
        private AgentServer open(SecretResolver secrets)
        {
            return new AgentServer(this.name, this.address, this.token.map(token -> Map.of("Authorization", "Bearer " + secrets.require(token.secret()))).orElse(Map.of()), this.tools, this.timeout);
        }
    }

    public AgentApi
    {
        servers = servers.map(List::copyOf);
    }

    public Agent open(SecretResolver secrets)
    {
        return new Agent(this.model.open(secrets), this.servers.orElse(List.of()).stream().map(server -> server.open(secrets)).toArray(AgentServer[]::new));
    }
}
