package com.noleme.flow.connect.commons;

import java.time.Duration;

/**
 * How addresses are read. {@link #DEFAULT} suits most flows.
 *
 * @param timeout how long {@link FlowHttp#get} and {@link FlowHttp#getBytes} wait for an answer. From Java 26 on, this includes its content:
 *                raise it for large downloads. A request that is given to {@link FlowHttp#send} has its own
 * @param longestReason how many bytes of a response that isn't a success are in the message of its failure
 */
public record HttpProperties(Duration timeout, int longestReason)
{
    public static final HttpProperties DEFAULT = new HttpProperties(Duration.ofMinutes(2), 500);

    public HttpProperties
    {
        if (!timeout.isPositive())
            throw new IllegalArgumentException("timeout has to be positive");
        if (longestReason < 0)
            throw new IllegalArgumentException("longestReason can't be negative");
    }
}
