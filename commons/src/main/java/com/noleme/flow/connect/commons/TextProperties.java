package com.noleme.flow.connect.commons;

/**
 * How texts are cut. {@link #DEFAULT} suits most flows.
 *
 * @param chunkSize how many bytes a chunk has, or a little less since it ends with a whole line. One with a longer line has more
 */
public record TextProperties(int chunkSize)
{
    public static final TextProperties DEFAULT = new TextProperties(1024 * 1024);

    public TextProperties
    {
        if (chunkSize < 1)
            throw new IllegalArgumentException("chunkSize is 1 or more");
    }
}
