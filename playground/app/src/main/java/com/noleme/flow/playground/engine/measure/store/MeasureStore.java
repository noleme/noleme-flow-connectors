package com.noleme.flow.playground.engine.measure.store;

import com.noleme.flow.playground.engine.measure.Measures;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Where what the runs measured is kept. It can be another place than the database that has the flows and their runs: nothing here
 * asks that they are deleted together. What is left of a deleted flow goes with {@link #forget}.
 */
public interface MeasureStore
{
    /** In place of what the same run had: one that lasts comes back with more. */
    void keep(Measures measures);

    /** Empty for a run that is too old, or that stopped before it measured anything. */
    Optional<Measures> find(String activation);

    /** Of the runs of a flow, the latest first. */
    List<Measures> latest(String flow, int most);

    /**
     * Those of the runs that started before that, and those beyond the latest ones of each flow. A run that is still in the history keeps its
     * own until then: many calls of a flow don't hide what its other runs measured.
     *
     * @param most how many of each flow stay
     * @return how many runs
     */
    int forget(Instant before, int most);
}
