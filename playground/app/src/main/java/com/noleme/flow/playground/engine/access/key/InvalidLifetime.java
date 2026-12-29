package com.noleme.flow.playground.engine.access.key;

import java.time.Duration;

/** How long an API key can't work. */
public final class InvalidLifetime extends RuntimeException
{
    InvalidLifetime(Duration longest)
    {
        super("A key works for 1 to " + longest.toDays() + " days");
    }
}
