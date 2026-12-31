package com.noleme.flow.playground.engine.endpoint;

import com.noleme.flow.playground.engine.endpoint.Endpoint.Verb;

/** A flow was called with another verb than the one of its API. */
public final class WrongVerb extends RuntimeException
{
    private final Verb right;

    WrongVerb(Verb right)
    {
        super("This flow is called with " + right);
        this.right = right;
    }

    public Verb right()
    {
        return this.right;
    }
}
