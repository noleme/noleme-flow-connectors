package com.noleme.flow.connect.module.step;

import com.noleme.flow.actor.loader.Loader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Logs the first values that it is given, to see what goes through an output. The latest ones aren't known before the end, which a stream
 * may not have.
 */
public final class FlowShowFirst<I> implements Loader<I>
{
    private final String name;
    private final int first;
    private final AtomicInteger seen = new AtomicInteger();

    private static final Logger logger = LoggerFactory.getLogger(FlowShowFirst.class);

    /**
     * @param first how many of them. The others are left out
     */
    public FlowShowFirst(String name, int first)
    {
        this.name = name;
        this.first = first;
    }

    @Override
    public void load(I value)
    {
        /* Without a count that goes on forever: a stream may never end */
        if (this.seen.get() < this.first && this.seen.getAndIncrement() < this.first)
            logger.info("{}: {}", this.name, value);
    }
}
