package com.noleme.flow.connect.module.type;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.List;
import java.util.Locale;

/** What a step does with what it is given. */
public enum Kind
{
    /** Gives what someone typed for the run. */
    INPUT,
    FROM,
    PIPE,
    /** Gives what has to be closed, once all that follows is done with it. */
    OPEN,
    JOIN,
    STREAM,
    ACCUMULATE,
    WAIT_FOR,
    OR,
    SINK,
    /** Keeps a result of the run, under the {@code name} of its settings. */
    COLLECT,
    /** Shows some values as the run goes, under the {@code name} of its settings. */
    SAMPLE,
    /** Is made of several nodes. */
    SLICE;

    /** What a file can say of such a step, besides its settings. noleme-flow has neither nonFatal nor with for what starts or ends a stream. */
    public List<String> options()
    {
        return switch (this) {
            case STREAM -> List.of("maxParallelism");
            case FROM, PIPE, OPEN, JOIN, SINK -> List.of("nonFatal", "with", "onError");
            case INPUT, ACCUMULATE, WAIT_FOR, OR, COLLECT, SAMPLE, SLICE -> List.of();
        };
    }

    /** As a UI is told, such as {@code wait-for}. */
    @Override
    @JsonValue
    public String toString()
    {
        return this.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
