package com.noleme.flow.playground.engine.activation;

import com.noleme.flow.playground.engine.activation.outcome.Outcome;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * One time that a flow was asked to run.
 *
 * @param inputs what it is given, by name, as someone typed it. The defaults are there too
 */
public record Activation(
    String id,
    String flow,
    String flowTitle,
    Map<String, String> inputs,
    Origin origin,
    State state,
    Instant askedAt,
    Optional<Instant> startedAt,
    Optional<Instant> stopAskedAt,
    Optional<Instant> endedAt
)
{
    /**
     * @param yaml the text that it runs, whether or not that was saved
     * @param outcome an {@link Outcome}: up to now while it runs. A lost one has none, nor has one that was stopped before its turn
     */
    public record Detail(Activation activation, String yaml, Optional<JsonNode> outcome) {}

    /** What asked for it: someone, a turn of its schedule, a schedule that keeps it always active, or a program that calls it. */
    public enum Origin { MANUAL, SCHEDULED, ALWAYS, CALL }

    /** {@code LOST} is for one that the server left running when it stopped: nothing can resume it. */
    public enum State
    {
        QUEUED, RUNNING, SUCCEEDED, FAILED, STOPPED, LOST;

        public boolean isOver()
        {
            return switch (this) {
                case QUEUED, RUNNING -> false;
                case SUCCEEDED, FAILED, STOPPED, LOST -> true;
            };
        }
    }
}
