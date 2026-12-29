package com.noleme.flow.playground.engine;

/** Not a NotFoundException: that one is also for the addresses of the page, which Quinoa answers. */
public final class Absent extends RuntimeException
{
    public Absent()
    {
        this("It doesn't exist, or no longer does");
    }

    public static Absent workspace(String id)
    {
        return new Absent("There is no workspace " + id);
    }

    public Absent(String message)
    {
        super(message);
    }
}
