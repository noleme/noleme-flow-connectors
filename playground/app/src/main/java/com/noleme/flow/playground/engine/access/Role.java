package com.noleme.flow.playground.engine.access;

/**
 * What someone may do in a workspace. Each one has all that the earlier ones have.
 */
public enum Role
{
    /** Only calls the flows that are APIs, and sees nothing of them. It's for a program. */
    CALLER,
    /** Also sees the flows, their runs and the connections. */
    VIEWER,
    /** Also runs the flows as they were saved, and decides when they run by themselves and which ones can be called. */
    OPERATOR,
    /** Also changes them, and the connections. */
    ADMIN;

    public Role atLeast(Role other)
    {
        return this.compareTo(other) < 0 ? other : this;
    }

    public Role atMost(Role other)
    {
        return this.compareTo(other) > 0 ? other : this;
    }
}
