package com.noleme.flow.playground.engine.activation;

/**
 * How many runs can go on at once, as an admin sets it.
 *
 * @param manual those that someone starts
 * @param scheduled those of the schedules
 */
public record RunLimits(int manual, int scheduled)
{
    /* Beyond that, the database is what they would all wait for */
    private static final int MOST = 1_000;

    public RunLimits
    {
        if (Math.min(manual, scheduled) < 1 || Math.max(manual, scheduled) > MOST)
            throw new IllegalArgumentException("Each of the two limits goes from 1 to " + MOST + " runs");
    }
}
