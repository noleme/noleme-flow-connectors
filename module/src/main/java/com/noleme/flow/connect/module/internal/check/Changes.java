package com.noleme.flow.connect.module.internal.check;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.FlowDefinition.Change;
import com.noleme.flow.connect.module.definition.FlowDefinition.Connection;
import com.noleme.flow.connect.module.definition.FlowDefinition.Step;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** What a flow changes in the steps of one that it uses. */
final class Changes
{
    /** Comes before the names of the connections of the flow that makes the changes. */
    static final String OUTSIDE = "../";

    private Changes() {}

    /**
     * The flow that is used, with the changes. One to a step that isn't there is left out.
     *
     * @param theirs the connections that the changes name
     */
    static FlowDefinition in(FlowDefinition used, Map<String, Change> changes, Map<String, Connection> theirs)
    {
        if (changes.isEmpty())
            return used;
        var connections = new LinkedHashMap<>(used.connections());
        theirs.forEach((name, one) -> connections.put(OUTSIDE + name, one));
        var steps = new LinkedHashMap<>(used.steps());
        changes.forEach((name, change) -> steps.computeIfPresent(name, (_, step) -> changed(step, fromOutside(change))));
        return new FlowDefinition(used.description(), connections, steps);
    }

    private static Step changed(Step step, Change change)
    {
        var all = both(new Change(step.connection(), step.config(), step.maxParallelism(), step.nonFatal(), Optional.of(step.with()), step.inside()), change);
        return new Step(step.type(), all.connection(), step.in(), all.config(), all.maxParallelism(), all.nonFatal(), all.with().orElse(Map.of()), all.inside(), step.onError());
    }

    /** The later one wins. */
    private static Change both(Change one, Change later)
    {
        var config = one.config() == null || later.config() == null ? Optional.ofNullable(later.config()).orElse(one.config()) : one.config().deepCopy().setAll(later.config());
        var inside = new LinkedHashMap<>(one.inside());
        later.inside().forEach((name, change) -> inside.merge(name, change, Changes::both));
        return new Change(
            later.connection().or(one::connection),
            config,
            later.maxParallelism().or(one::maxParallelism),
            later.nonFatal().or(one::nonFatal),
            later.with().or(one::with),
            inside
        );
    }

    /** As the flow that is changed has it. */
    private static Change fromOutside(Change change)
    {
        var inside = new LinkedHashMap<>(change.inside());
        inside.replaceAll((_, one) -> fromOutside(one));
        return new Change(change.connection().map(OUTSIDE::concat), change.config(), change.maxParallelism(), change.nonFatal(), change.with(), inside);
    }
}
