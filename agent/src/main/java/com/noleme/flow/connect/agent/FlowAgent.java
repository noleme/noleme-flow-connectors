package com.noleme.flow.connect.agent;

import com.noleme.flow.actor.transformer.Transformer;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Gives values to an agent. The {@link Agent} is given: it can be shared by any number of flows, and whoever opened it closes it.
 * Each value is at least one request, that is billed.
 */
public final class FlowAgent
{
    private FlowAgent() {}

    /**
     * Gives what the agent answers about a text.
     */
    public static Transformer<String, String> ask(Agent agent, AgentTask task)
    {
        return value -> agent.answer(task, Optional.empty(), value);
    }

    /**
     * Gives an item with these fields, that the agent finds in a text. A field is null when the text doesn't tell it.
     */
    public static Transformer<String, Map<String, Object>> extract(Agent agent, AgentTask task, List<AgentField> fields)
    {
        var all = List.copyOf(fields);
        var schema = AgentField.schemaOf(all);
        return value -> AgentField.read(agent.answer(task, Optional.of(schema), value), all);
    }
}
