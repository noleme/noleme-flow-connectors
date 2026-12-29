package com.noleme.flow.playground.engine.chat.assistant;

import com.noleme.flow.playground.engine.chat.Said;

import java.util.function.Consumer;

/**
 * The side of an {@link Assistant} in a chat. It holds all that the assistant remembers of it, and goes with the chat.
 */
@FunctionalInterface
public interface Conversation
{
    /**
     * Returns when the answer is over. An interruption stops it. There is one at a time.
     *
     * @param page takes what the answer is made of, as it comes
     */
    void answer(String question, Consumer<Said> page) throws Exception;
}
