package com.noleme.flow.playground.api;

/** What a request sends isn't what it takes. The message tells what is. */
public final class InvalidBody extends RuntimeException
{
    public InvalidBody(String message)
    {
        super(message);
    }
}
