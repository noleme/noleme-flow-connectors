package com.noleme.flow.connect.agent.model;

/**
 * A model, at whoever serves it. It goes on until it has an answer: it can call tools and read what they return, several times over.
 */
public interface AgentModel extends AutoCloseable
{
    /**
     * Returns the answer, without what the model tells before it calls a tool. It is JSON if the question has a schema.
     *
     * @throws java.io.IOException if there is no whole answer, with the reason
     */
    String answer(AgentQuestion question) throws Exception;

    /** Starts a conversation. Nothing is sent before its first question. */
    AgentConversation begin();

    @Override
    void close();
}
