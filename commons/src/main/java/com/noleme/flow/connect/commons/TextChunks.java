package com.noleme.flow.connect.commons;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/**
 * Cuts what an open stream holds into chunks that end where a line does. It reads each of them before it gives it, as a stream
 * can only be read once, from its start.
 */
final class TextChunks implements Generator<InputStream>
{
    private final InputStream in;
    private final int size;
    /* The start of a line whose end hasn't been read */
    private byte[] rest = new byte[0];

    /* An array can't have twice that */
    private static final int LONGEST_LINE = 1024 * 1024 * 1024;

    TextChunks(InputStream in, int size)
    {
        this.in = in;
        this.size = size;
    }

    @Override
    public Next<InputStream> next() throws IOException
    {
        var bytes = this.rest;
        while (true)
        {
            int from = bytes.length;
            if (from >= LONGEST_LINE)
                throw new IOException("there is no line break in " + from + " bytes: only a text with lines can be cut in chunks");
            /* Twice as much each time: a very long line would be copied over and over */
            bytes = Arrays.copyOf(bytes, from + Math.max(this.size, from));
            int length = from + this.in.readNBytes(bytes, from, bytes.length - from);
            boolean isOver = length < bytes.length;
            int end = isOver ? length : lineEnd(bytes, from);
            if (end == 0 && !isOver)
                continue;

            this.rest = Arrays.copyOfRange(bytes, end, length);
            return end == 0 ? Next.end() : Next.item(new ByteArrayInputStream(bytes, 0, end));
        }
    }

    /**
     * @param from where to look from: there is no line break before
     * @return where the last whole line ends, 0 if there is none
     */
    private static int lineEnd(byte[] bytes, int from)
    {
        for (int i = bytes.length; i > from; i--)
        {
            if (bytes[i - 1] == '\n')
                return i;
        }
        return 0;
    }
}
