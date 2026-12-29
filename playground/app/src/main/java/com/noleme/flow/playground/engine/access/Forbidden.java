package com.noleme.flow.playground.engine.access;

/**
 * Someone asked for what they may not do. They know that it is there: what they may not see is absent.
 */
public final class Forbidden extends RuntimeException
{
    public Forbidden(String message)
    {
        super(message);
    }
}
