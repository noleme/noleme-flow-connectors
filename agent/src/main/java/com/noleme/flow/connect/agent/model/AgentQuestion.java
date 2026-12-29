package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.tool.AgentTool;
import com.noleme.flow.connect.agent.tool.ServerTools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * All that a model needs to answer about one value.
 *
 * @param tools functions of the application that it can call
 * @param servers MCP servers that it can use as well. {@link #allTools} has theirs, for a model that is given each tool
 * @param schema the JSON Schema of the answer. Without one, it is a text
 */
public record AgentQuestion(Optional<String> instructions, String message, List<AgentTool> tools, List<ServerTools> servers, Optional<Map<String, Object>> schema, AgentProperties properties)
{
    public AgentQuestion
    {
        tools = List.copyOf(tools);
        servers = List.copyOf(servers);
    }

    /**
     * All that the model can call, wherever it is. Each server is asked for its own.
     *
     * @throws IOException if a server doesn't give them
     */
    public List<AgentTool> allTools() throws IOException
    {
        var all = new ArrayList<>(this.tools);
        for (var server : this.servers)
            all.addAll(server.all());
        var names = new HashSet<String>();
        for (var tool : all)
            if (!names.add(tool.name()))
                throw new IllegalArgumentException("two tools are named " + tool.name());
        return List.copyOf(all);
    }
}
