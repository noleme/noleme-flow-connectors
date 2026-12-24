package com.noleme.flow.connect.support;

import com.noleme.flow.actor.transformer.Transformer;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counts the streams that a flow opened, and those that it didn't close.
 */
public final class Opened
{
    private final AtomicInteger total = new AtomicInteger();
    private final AtomicInteger open = new AtomicInteger();

    public <I> Transformer<I, InputStream> counting(Transformer<I, InputStream> opener)
    {
        return input -> new Counted(opener.transform(input));
    }

    public int total()
    {
        return this.total.get();
    }

    public int stillOpen()
    {
        return this.open.get();
    }

    private final class Counted extends FilterInputStream
    {
        private boolean closed;

        Counted(InputStream in)
        {
            super(in);
            Opened.this.total.incrementAndGet();
            Opened.this.open.incrementAndGet();
        }

        @Override
        public void close() throws IOException
        {
            if (!this.closed)
                Opened.this.open.decrementAndGet();
            this.closed = true;
            super.close();
        }
    }
}
