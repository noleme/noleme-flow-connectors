package com.noleme.flow.connect.module.variable;

import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * What the variables are told of a run. The flows that its flow uses as steps are given the same.
 *
 * @param uid what the application knows the flow by, which never changes
 * @param name what other flows use it by
 * @param title what it is shown as
 * @param at when the run was for, on the clock of who asked for it. It may start later
 */
public record RunContext(Optional<String> uid, Optional<String> name, Optional<String> title, ZonedDateTime at)
{
    /** For a flow that nothing is known of. */
    public static RunContext now()
    {
        return new RunContext(Optional.empty(), Optional.empty(), Optional.empty(), ZonedDateTime.now());
    }

    public RunContext named(String name)
    {
        return new RunContext(this.uid, Optional.of(name), this.title, this.at);
    }
}
