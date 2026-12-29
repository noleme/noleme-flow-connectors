package com.noleme.flow.connect.agent.model;

import java.util.function.Consumer;

/**
 * Questions to a model, where each follows from those before it. There is one question at a time.
 */
@FunctionalInterface
public interface AgentConversation
{
    /**
     * Returns the answer, as {@link AgentModel#answer} does. An interruption stops it. A question that has no whole answer is forgotten.
     *
     * @param question with its instructions and its tools: they aren't those of the former questions
     * @param listener takes what the answer is made of, as it comes, from one thread or another
     */
    String answer(AgentQuestion question, Consumer<AgentEvent> listener) throws Exception;
}
