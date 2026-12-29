package com.noleme.flow.connect.agent.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.agent.Agent;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentTask;
import com.noleme.flow.connect.agent.FlowAgent;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.Multiline;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * Gives a value to an agent, with what to do with it, and returns what it answers.
 */
public final class AgentAsk<I> implements Transformer<I, String>
{
    private final Transformer<String, String> ask;

    public AgentAsk(
        Agent agent,
        @JsonPropertyDescription("What to do with the value, such as `Sum up this article in two sentences`. The agent gets the value after it") @Multiline String prompt,
        @JsonPropertyDescription("Who the agent is and the rules that it follows, such as `You write for doctors. Always answer in French`") @Multiline Optional<String> instructions,
        @JsonPropertyDescription("The MCP servers that the agent can use, by their names in the connection") Optional<List<String>> servers,
        @JsonUnwrapped AgentProperties properties
    )
    {
        this.ask = FlowAgent.ask(agent, new AgentTask(prompt, instructions, servers.orElse(List.of()), List.of(), properties));
    }

    @Override
    public String transform(I value) throws Exception
    {
        return this.ask.transform(textOf(value));
    }

    /** A text as it is, and anything else as JSON. */
    static String textOf(Object value)
    {
        return new String(Items.bytes(value), StandardCharsets.UTF_8);
    }
}
