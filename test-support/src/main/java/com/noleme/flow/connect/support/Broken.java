package com.noleme.flow.connect.support;

import java.io.IOException;
import java.io.InputStream;

/**
 * A stream whose source fails after a number of bytes, as a connection that drops does.
 */
public final class Broken extends InputStream
{
    private long left;

    public Broken(long after)
    {
        this.left = after;
    }

    @Override
    public int read() throws IOException
    {
        if (this.left-- <= 0)
            throw new IOException("dropped");
        return 'x';
    }
}
