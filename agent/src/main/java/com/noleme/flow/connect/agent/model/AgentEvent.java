package com.noleme.flow.connect.agent.model;

import java.util.Map;

/**
 * What comes while a model answers, in order.
 */
public sealed interface AgentEvent
{
    /** The next characters of what the model says, before a call too. */
    record Text(String text) implements AgentEvent {}

    /**
     * The model calls a tool.
     *
     * @param tool its name. That of an MCP server starts with the name of the server, as in {@code tickets_search}
     */
    record Call(String id, String tool, Map<String, Object> input) implements AgentEvent {}

    /** @param id that of the call which is over */
    record Called(String id, boolean isFailed) implements AgentEvent {}
}
