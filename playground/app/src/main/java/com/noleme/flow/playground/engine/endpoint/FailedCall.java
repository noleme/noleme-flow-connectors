package com.noleme.flow.playground.engine.endpoint;

import java.util.Optional;

/**
 * A call that was right, and has no answer. Why a flow failed isn't told: whoever calls it may not see the flow.
 */
public final class FailedCall extends RuntimeException
{
    private final Reason reason;
    private final Optional<String> run;

    /** @param run the id of the one that tells the rest, to those who may see it */
    FailedCall(Reason reason, String message, Optional<String> run)
    {
        super(message);
        this.reason = reason;
        this.run = run;
    }

    public Reason reason()
    {
        return this.reason;
    }

    public Optional<String> run()
    {
        return this.run;
    }

    /** {@code BUSY}: too many of them run already, and this one didn't. {@code STOPPING}: the server is, and nothing goes on with this one. */
    public enum Reason { BUSY, FAILED, TOO_LONG, STOPPING }
}
