package com.noleme.flow.connect.agent;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.settings.Limits;

import java.util.Optional;

/**
 * How far a model can go for one value.
 */
public record AgentProperties(
    @JsonPropertyDescription("How much the model thinks. More is better for hard tasks, but it's slower and it costs more. If empty, the model has its own default. Some models don't take it") Optional<Effort> effort,
    @JsonPropertyDescription("The longest answer to accept, in tokens, with what the model thinks before it answers. A token is about 4 characters") @Limits(min = 1) int longestAnswer,
    @JsonPropertyDescription("How many times the model can call its tools and read what they return, for one value") @Limits(min = 1) int turns
) {
    public static final AgentProperties DEFAULT = new AgentProperties(Optional.empty(), 16_000, 10);

    public AgentProperties
    {
        if (longestAnswer < 1 || turns < 1)
            throw new IllegalArgumentException("longestAnswer and turns are 1 or more");
    }

    /** The same, with more or less thinking. */
    public AgentProperties withEffort(Effort effort)
    {
        return new AgentProperties(Optional.of(effort), this.longestAnswer, this.turns);
    }

    public enum Effort { LOW, MEDIUM, HIGH, XHIGH, MAX }
}
