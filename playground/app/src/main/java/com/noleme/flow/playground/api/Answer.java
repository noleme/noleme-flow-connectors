package com.noleme.flow.playground.api;

import java.util.Map;

/**
 * What every endpoint answers in JSON.
 *
 * @param payload null for an error
 */
public record Answer<T>(Status status, T payload)
{
    /**
     * @param message for who uses the page
     * @param metadata such as the problems of a flow that can't run
     */
    public record Status(String message, Map<String, Object> metadata) {}

    public static <T> Answer<T> of(T payload)
    {
        return new Answer<>(new Status("", Map.of()), payload);
    }

    static Answer<Void> error(String message, Map<String, Object> metadata)
    {
        return new Answer<>(new Status(message, metadata), null);
    }
}
