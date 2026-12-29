package com.noleme.flow.connect.agent;

import com.noleme.flow.connect.agent.tool.AgentTool;

import java.util.List;
import java.util.Optional;

/**
 * What to do with each value: {@code AgentTask.of("Sum up this article in two sentences")}.
 *
 * @param instructions who the agent is, and the rules that it follows
 * @param servers the MCP servers that it can use, among those that the {@link Agent} has
 * @param tools functions that it can call
 */
public record AgentTask(String prompt, Optional<String> instructions, List<String> servers, List<AgentTool> tools, AgentProperties properties)
{
    public AgentTask
    {
        if (prompt.isBlank())
            throw new IllegalArgumentException("prompt can't be empty");
        instructions = instructions.filter(text -> !text.isBlank());
        servers = servers.stream().distinct().toList();
        tools = List.copyOf(tools);
    }

    public static AgentTask of(String prompt)
    {
        return new AgentTask(prompt, Optional.empty(), List.of(), List.of(), AgentProperties.DEFAULT);
    }

    public AgentTask withInstructions(String instructions)
    {
        return new AgentTask(this.prompt, Optional.of(instructions), this.servers, this.tools, this.properties);
    }

    public AgentTask withServers(String... names)
    {
        return new AgentTask(this.prompt, this.instructions, List.of(names), this.tools, this.properties);
    }

    public AgentTask withTools(AgentTool... tools)
    {
        return new AgentTask(this.prompt, this.instructions, this.servers, List.of(tools), this.properties);
    }

    public AgentTask withProperties(AgentProperties properties)
    {
        return new AgentTask(this.prompt, this.instructions, this.servers, this.tools, properties);
    }
}
