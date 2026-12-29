package com.noleme.flow.playground.engine.activation;


import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;

import java.util.List;

/** The flow can't run, or isn't given all its inputs. */
public final class RefusedActivation extends RuntimeException
{
    private final List<Problem> problems;

    RefusedActivation(List<Problem> problems)
    {
        super("This flow can't run: " + problems.getFirst());
        this.problems = List.copyOf(problems);
    }

    public List<Problem> problems()
    {
        return this.problems;
    }
}
