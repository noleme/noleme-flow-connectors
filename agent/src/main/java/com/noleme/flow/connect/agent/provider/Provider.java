package com.noleme.flow.connect.agent.provider;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.module.secret.SecretResolver;

/**
 * Who serves a model, with what it takes to reach it. Each has settings of its own, and opens its model.
 */
@JsonTypeInfo(use = Id.NAME, property = "provider")
@JsonSubTypes({
    @Type(value = Anthropic.class, name = "ANTHROPIC"),
    @Type(value = OpenAi.class, name = "OPENAI"),
    @Type(value = Compatible.class, name = "COMPATIBLE"),
    @Type(value = ClaudeCode.class, name = "CLAUDE_CODE")
})
public sealed interface Provider permits Anthropic, OpenAi, Compatible, ClaudeCode
{
    /** The model, ready to answer. Nothing is sent before it has a question. */
    AgentModel open(SecretResolver secrets);
}
