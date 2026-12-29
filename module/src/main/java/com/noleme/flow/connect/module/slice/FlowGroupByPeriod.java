package com.noleme.flow.connect.module.slice;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Window;
import com.noleme.flow.slice.Slice;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;

/**
 * Groups the items of a stream by period, for a stream that is {@code timed}. A period that isn't over is left for the next run.
 */
public final class FlowGroupByPeriod<I> extends Slice<FlowOut<I>, FlowGroupByPeriod.Period<I>>
{
    private final Duration every;

    public record Period<I>(FlowOut<Instant> start, FlowOut<Collection<I>> items) {}

    /** @param start that of the period, which its items don't tell */
    private record During<I>(Instant start, Collection<I> items) {}

    public FlowGroupByPeriod(@JsonPropertyDescription("The length of a period: `PT1H` for an hour, or `P1D` for a day") Duration every)
    {
        super("per period");
        this.every = every;
    }

    @Override
    protected Period<I> define(FlowOut<I> items)
    {
        var periods = items.accumulate(Window.tumbling(this.every), During<I>::new).name("group by period");
        return new Period<>(periods.pipe(During::start), periods.pipe(During::items));
    }
}
