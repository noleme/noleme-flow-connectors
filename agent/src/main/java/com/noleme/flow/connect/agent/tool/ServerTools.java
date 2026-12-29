package com.noleme.flow.connect.agent.tool;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The tools of an MCP server. The session starts when they are first needed, and any number of agents share it.
 */
public final class ServerTools implements AutoCloseable
{
    private final AgentServer server;
    private final McpSyncClient client;

    private static final TypeReference<Map<String, Object>> SCHEMA = new TypeReference<>() {};
    private static final JsonMapper JSON = new JsonMapper();

    public ServerTools(AgentServer server)
    {
        var address = server.address();
        var headers = HttpRequest.newBuilder();
        server.token().ifPresent(token -> headers.header("Authorization", "Bearer " + token));
        this.server = server;
        this.client = McpClient
            .sync(HttpClientStreamableHttpTransport.builder(address.resolve("/").toString())
                .endpoint(address.getRawPath() + (address.getRawQuery() == null ? "" : "?" + address.getRawQuery()))
                .requestBuilder(headers)
                .build())
            .requestTimeout(server.timeout())
            .build();
    }

    public AgentServer server()
    {
        return this.server;
    }

    /** Those that the server has at this time. */
    public List<AgentTool> all() throws IOException
    {
        var all = this.list().stream().collect(Collectors.toMap(Tool::name, tool -> tool));
        for (var name : this.server.tools().orElse(List.of()))
            if (!all.containsKey(name))
                throw new IOException("The MCP server " + this.server.name() + " has no tool named " + name);
        /* In the same order each time: a model reads faster what it has just read */
        return this.server.tools().orElseGet(() -> all.keySet().stream().sorted().toList()).stream().map(all::get).map(this::toolOf).toList();
    }

    private List<Tool> list() throws IOException
    {
        try {
            return this.client.listTools().tools();
        }
        catch (RuntimeException e) {
            throw new IOException("The MCP server " + this.server.name() + " doesn't give its tools: " + reasonOf(e), e);
        }
    }

    /* Two servers can have a tool of the same name */
    private AgentTool toolOf(Tool tool)
    {
        var name = (this.server.name() + "_" + tool.name()).replaceAll("[^a-zA-Z0-9_-]", "_");
        return new AgentTool(name, Optional.ofNullable(tool.description()).orElse(""), JSON.convertValue(tool.inputSchema(), SCHEMA), input -> read(this.client.callTool(new CallToolRequest(tool.name(), input))));
    }

    /* shortcut: only texts are given to the model, until someone needs the pictures that a tool returns */
    private static String read(CallToolResult result) throws IOException
    {
        var text = result.content().stream().filter(TextContent.class::isInstance).map(part -> ((TextContent) part).text()).collect(Collectors.joining("\n"));
        if (Boolean.TRUE.equals(result.isError()))
            throw new IOException(text);
        return text.isEmpty() && result.structuredContent() != null ? JSON.writeValueAsString(result.structuredContent()) : text;
    }

    private static String reasonOf(Throwable error)
    {
        var last = error;
        while (last.getCause() != null)
            last = last.getCause();
        return Optional.ofNullable(last.getMessage()).orElse(last.toString());
    }

    @Override
    public void close()
    {
        this.client.close();
    }
}
