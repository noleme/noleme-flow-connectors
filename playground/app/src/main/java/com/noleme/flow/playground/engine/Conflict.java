package com.noleme.flow.playground.engine;

/** Someone else has that name, or saved it meanwhile, or it is in use. */
public final class Conflict extends RuntimeException
{
    public Conflict(String message)
    {
        super(message);
    }
}
