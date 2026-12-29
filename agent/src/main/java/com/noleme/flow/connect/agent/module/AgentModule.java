package com.noleme.flow.connect.agent.module;

import com.noleme.flow.connect.agent.Agent;
import com.noleme.flow.connect.agent.AgentApi;
import com.noleme.flow.connect.agent.step.AgentAsk;
import com.noleme.flow.connect.agent.step.AgentExtractItem;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;

/**
 * Agents, on the models of any provider.
 */
public record AgentModule() implements FlowModule<Agent>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "agent");
    }

    @Override
    public String description()
    {
        return "Gives values to an AI agent, with the model of your choice: from Anthropic, from OpenAI, from any server with the same API as OpenAI, such as Mistral or Ollama, or from the `claude` command of the server that runs the flows.\n\n- It needs a connection with a model. Each value is at least one request, which most providers bill: try a flow on a few values first.\n- An agent can use the MCP servers of its connection, if its step names them.\n- A model can be wrong: check what matters.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM19 15l.9 2.1L22 18l-2.1.9L19 21l-.9-2.1L16 18l2.1-.9z"));
    }

    @Override
    public Class<Agent> needs()
    {
        return Agent.class;
    }

    @Override
    public Optional<ConnectionType<Agent, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("A model: at its provider, on a server of your own, or in Claude Code", AgentApi.class, AgentApi::open));
    }

    @Override
    public List<NodeType<Agent, ?>> types()
    {
        return List.of(
            NodeType.of("ask", "Gives a value to an agent, and returns what it answers as a text", AgentAsk.class),
            NodeType.of("extract", "Has an agent find the fields that you choose in a value, such as a letter or a page, and returns them as an item", AgentExtractItem.class)
        );
    }
}
