package com.noleme.flow.connect.module.description;

import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.type.Kind;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What a step is made of: the nodes that its type makes, of which a slice has several.
 *
 * @param inputs the id that stands for each input, by its name: {@link Inner#from} refers to it
 * @param nodes each after those it follows
 * @param outputs the id of the node that gives each output, by its name
 */
public record Inside(Map<String, String> inputs, List<Inner> nodes, Map<String, String> outputs)
{
    /**
     * @param kind as for a type of step, such as {@code pipe}
     * @param label its name, or else the class of its actor. A lambda has none
     * @param at the line that makes it, or its type for a step of a flow
     * @param slices the slices it is in, from the outermost, within that of the step
     * @param from the ids of what it follows, or waits for
     * @param settings the ids of the inputs that its settings name, for a step of a flow: with the changes of the one that uses it
     * @param step for a step of a flow, as it is there: without the changes of the one that uses it
     */
    public record Inner(String id, Kind kind, Optional<String> label, Optional<String> at, List<String> slices, List<String> from, List<String> settings, Optional<FlowDefinition.Step> step) {}
}
