package com.noleme.flow.connect.module.run;

import com.noleme.flow.DeadLetter;

/**
 * Is told what a run doesn't give: what failed without stopping it, and what someone wants to see as it goes. It also tells
 * at what pace its streams go. Several threads call it at once. If it fails, so does the run.
 */
@FunctionalInterface
public interface Watcher
{
    /**
     * A step that says {@code nonFatal} failed: what follows it is skipped, and the run goes on.
     *
     * @param step its name in the file. In a flow that is a step of another, that one comes first: {@code orders/by-courier}
     * @param letter what the step was given, which is null for one that takes nothing, or the first input for a join
     */
    void failed(String step, DeadLetter<?> letter) throws Exception;

    /**
     * A {@code flow.sample} was given a value.
     *
     * @param step its name, with the same names before it
     * @param name that of the sample, with the same names before it
     * @param last how many of the latest values are worth keeping. The others are only counted
     */
    default void saw(String step, String name, int last, Object value) throws Exception {}

    /**
     * Asked before each item of a step that is a stream. One that waits is asked again a little later.
     *
     * @param step its name, with the same names before it
     */
    default Pace paceOf(String step)
    {
        return Pace.GO_ON;
    }
}
