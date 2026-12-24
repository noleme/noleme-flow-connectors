package com.noleme.flow.connect.support;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.List;

/**
 * A stream as a network gives it: a chunk at a time, and never anything available ahead. It may drop at the end.
 */
public final class Chunks extends InputStream
{
    private final Iterator<byte[]> chunks;
    private final boolean drops;
    private byte[] current = new byte[0];
    private int at;
    private int given;

    public Chunks(Iterable<byte[]> chunks, boolean drops)
    {
        this.chunks = chunks.iterator();
        this.drops = drops;
    }

    public static Chunks of(byte[]... chunks)
    {
        return new Chunks(List.of(chunks), false);
    }

    /**
     * @return how many chunks were read, at least in part
     */
    public int given()
    {
        return this.given;
    }

    @Override
    public int read() throws IOException
    {
        var one = new byte[1];
        return this.read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException
    {
        while (this.at == this.current.length)
        {
            if (!this.chunks.hasNext() && this.drops)
                throw new IOException("dropped");
            if (!this.chunks.hasNext())
                return -1;
            this.current = this.chunks.next();
            this.at = 0;
            this.given++;
        }
        int size = Math.min(length, this.current.length - this.at);
        System.arraycopy(this.current, this.at, bytes, offset, size);
        this.at += size;
        return size;
    }
}
