package com.noleme.flow.playground.engine.chat;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import tools.jackson.databind.JsonNode;

/**
 * What a chat is made of, in the order it comes.
 */
@JsonTypeInfo(use = Id.NAME, property = "kind")
@JsonSubTypes({
    @Type(value = Said.Mine.class, name = "mine"),
    @Type(value = Said.Text.class, name = "text"),
    @Type(value = Said.Call.class, name = "call"),
    @Type(value = Said.Called.class, name = "called"),
    @Type(value = Said.Ask.class, name = "ask"),
    @Type(value = Said.Failed.class, name = "failed")
})
public sealed interface Said
{
    /** What the person said. */
    record Mine(String text) implements Said {}

    /** The next characters of a text in Markdown. */
    record Text(String text) implements Said {}

    /** It uses a tool of the playground. */
    record Call(String id, String tool, JsonNode arguments) implements Said {}

    /** @param id that of the call */
    record Called(String id, boolean isRefused) implements Said {}

    /** It wants to use a tool that changes or runs something, and waits for a {@link Reply}. */
    record Ask(String id, String tool, JsonNode arguments) implements Said {}

    /** The answer ends here, for this reason. */
    record Failed(String message) implements Said {}
}
