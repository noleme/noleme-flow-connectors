package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.AgentProperties;

import java.io.IOException;
import java.util.Optional;

/** Why a model has no answer, in the same words whoever serves it. */
final class NoAnswer
{
    private NoAnswer() {}

    static IOException declined(Optional<String> why)
    {
        return new IOException("The model declined to answer" + why.map(reason -> ": " + reason).orElse(""));
    }

    static IOException tooLong(AgentProperties properties)
    {
        return new IOException("The answer has more than " + properties.longestAnswer() + " tokens. Raise this limit, or ask for less");
    }

    static IOException tooManyTurns(AgentProperties properties)
    {
        return new IOException("The agent still has no answer after " + properties.turns() + " turns. Raise this limit, or ask for less");
    }

    static IOException withoutItsFields()
    {
        return new IOException("The answer doesn't have the fields that it was asked for. Asking again can work. Otherwise, check that the prompt and the fields ask for the same thing");
    }

    static IOException stopped(String reason)
    {
        return new IOException("The answer stopped before its end: " + reason);
    }
}
