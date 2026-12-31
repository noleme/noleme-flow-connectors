package com.noleme.flow.playground.engine.flow;

import com.noleme.flow.connect.module.variable.RunContext;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * A flow as it was last saved, or as it was opened if it never was. Its text is what counts: the graph is drawn from it.
 *
 * @param name what others use it by, as in {@code flows.name}: no other flow has it, in any workspace, and it doesn't change. Empty until the first save
 * @param title what it is shown as: its name, until someone gives it another one
 * @param workspace the id of the one that it is in
 * @param version goes up at each save. 0 until the first one
 * @param layout where someone put the steps in the graph, by name. The others go where the page finds room
 */
public record SavedFlow(String id, Optional<String> name, String title, String workspace, long version, String yaml, Instant updatedAt, Map<String, Place> layout)
{
    public SavedFlow
    {
        layout = Map.copyOf(layout);
    }

    /** What its variables are made from, for a run at that time that hasn't started. */
    public RunContext at(ZonedDateTime time)
    {
        return new RunContext(Optional.of(this.id), this.name, Optional.of(this.title), time);
    }

    /** To check it before a run: what is only known once that starts has a value of the same form. */
    public RunContext asIfStarted(ZonedDateTime time)
    {
        return this.at(time).started(this.id, time.toInstant());
    }

    public record Place(double x, double y) {}

    public record Version(long version, Instant savedAt) {}
}
