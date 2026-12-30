package com.noleme.flow.connect.commons.internal;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpTimeoutException;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The answer of a server, which is over once the time limit of its request is. Any other failure stays one.
 */
public final class EndAtTimeout extends FilterInputStream
{
    private static final int END = -1;

    public EndAtTimeout(InputStream answer)
    {
        super(answer);
    }

    @Override
    public int read() throws IOException
    {
        try {
            return super.read();
        }
        catch (IOException e) {
            return endOf(e);
        }
    }

    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException
    {
        try {
            return super.read(bytes, offset, length);
        }
        catch (IOException e) {
            return endOf(e);
        }
    }

    /* The JDK's client says that the answer is closed, because of the timeout */
    private static int endOf(IOException e) throws IOException
    {
        if (Stream.<Throwable>iterate(e, Objects::nonNull, Throwable::getCause).anyMatch(HttpTimeoutException.class::isInstance))
            return END;
        throw e;
    }
}
