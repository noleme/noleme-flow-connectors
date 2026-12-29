package com.noleme.flow.playground.engine.chat.assistant;

/**
 * Answers in the chats, with the tools of the playground's MCP server, and maybe the web. It has nothing else.
 */
@FunctionalInterface
public interface Assistant extends AutoCloseable
{
    /** The header that tells the MCP server which chat a call comes from, and for whom it is. */
    String PASS = "X-Playground-Chat";

    /** @param pass what the calls that come back give. It opens what the person of the chat may do: nobody else sees it */
    Conversation begin(String pass);

    @Override
    default void close() {}
}
