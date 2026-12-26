package com.noleme.flow.connect.support;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counts the steps that run at once. The first ones wait for each other: otherwise, a slow machine could be done with one before
 * the next one is there.
 */
public final class Overlap
{
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicInteger most = new AtomicInteger();
    private final CountDownLatch together;

    /**
     * @param expected how many should run at once
     */
    public Overlap(int expected)
    {
        this.together = new CountDownLatch(expected);
    }

    /**
     * Counts a step until what this returns is closed.
     */
    public AutoCloseable enter() throws InterruptedException
    {
        this.most.accumulateAndGet(this.running.incrementAndGet(), Math::max);
        this.together.countDown();
        /* If the others never come, the step goes on, and most() tells how many there were */
        this.together.await(10, TimeUnit.SECONDS);
        return this.running::decrementAndGet;
    }

    /**
     * @return how many ran at once, at most
     */
    public int most()
    {
        return this.most.get();
    }
}
