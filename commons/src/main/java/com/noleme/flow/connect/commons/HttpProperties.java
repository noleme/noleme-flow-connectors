package com.noleme.flow.connect.commons;

/**
 * How responses are read. {@link #DEFAULT} suits most flows.
 *
 * @param longestReason how many bytes of a response that isn't a success are in the message of its failure
 */
public record HttpProperties(int longestReason)
{
    public static final HttpProperties DEFAULT = new HttpProperties(500);

    public HttpProperties
    {
        if (longestReason < 0)
            throw new IllegalArgumentException("longestReason can't be negative");
    }
}
