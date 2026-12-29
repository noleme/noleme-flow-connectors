package com.noleme.flow.connect.module.run;

/** What someone wants of a stream while it runs. */
public enum Pace
{
    GO_ON,
    /** It gives nothing until it goes on again. What it gave already does. */
    WAIT,
    /** It ends there, as if it had no more for this run: what follows it completes with what it gave. */
    STOP,
}
