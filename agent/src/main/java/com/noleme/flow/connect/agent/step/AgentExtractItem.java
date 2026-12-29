package com.noleme.flow.connect.agent.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.agent.Agent;
import com.noleme.flow.connect.agent.AgentField;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentTask;
import com.noleme.flow.connect.agent.FlowAgent;
import com.noleme.flow.connect.module.settings.Multiline;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Has an agent read a value, and returns an item with the fields that it finds.
 */
public final class AgentExtractItem<I> implements Transformer<I, Map<String, Object>>
{
    private final Transformer<String, Map<String, Object>> extract;

    public AgentExtractItem(
        Agent agent,
        @JsonPropertyDescription("What the value is and what to look for, such as `This is an email from a customer. Find what it asks for`") @Multiline String prompt,
        @JsonPropertyDescription("The fields to return. One that the value doesn't tell is empty") List<AgentField> fields,
        @JsonPropertyDescription("Who the agent is and the rules that it follows, such as `When an amount has no currency, assume euros`") @Multiline Optional<String> instructions,
        @JsonPropertyDescription("The MCP servers that the agent can use, by their names in the connection") Optional<List<String>> servers,
        @JsonUnwrapped AgentProperties properties
    )
    {
        this.extract = FlowAgent.extract(agent, new AgentTask(prompt, instructions, servers.orElse(List.of()), List.of(), properties), fields);
    }

    @Override
    public Map<String, Object> transform(I value) throws Exception
    {
        return this.extract.transform(AgentAsk.textOf(value));
    }
}
