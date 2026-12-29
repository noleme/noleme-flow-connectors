package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.CheckedFlow.Shared;
import com.noleme.flow.connect.module.internal.code.Given.Output;
import com.noleme.flow.connect.module.internal.code.Parts.Place;

import java.util.List;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;

/**
 * The method that makes the nodes of a flow.
 *
 * @param connections what it takes first: the parameter of each
 * @param inputs what it takes then: the parameter of each, by key
 * @param variables what it takes last: the parameter of each, by name
 * @param linked those that are nodes, by key. The others are values
 * @param outputs what its results are for who calls it, by name
 * @param parts of its flow, which nothing in it joins
 * @param record that of the nodes that it returns, if there are several
 * @param problems what can't be written. The text isn't of use then
 */
record Method(
    String name,
    SequencedMap<Shared, String> connections,
    SequencedMap<String, String> inputs,
    SequencedMap<String, String> variables,
    Set<String> linked,
    SequencedMap<String, Output> outputs,
    List<Part> parts,
    List<Kept> kept,
    Optional<String> record,
    String text,
    List<Problem> problems
)
{
    /**
     * Steps that links lead from one to another. A run finds the others from any of them, and it has to be given one.
     *
     * @param inputs those of the nodes that the method is given, by key
     * @param results by name
     * @param access what gets one of its nodes from what the method returns. Empty for a part that only follows what the method is given
     */
    record Part(Set<String> inputs, Set<String> results, Optional<String> access) {}

    /**
     * One of the nodes that it returns.
     *
     * @param component what the record calls it
     * @param type that of the component
     * @param node what has it, such as a variable
     * @param end what it is the last step of, for a node of a part without a result. Empty for a result
     */
    record Kept(String step, String component, String type, Chain node, Optional<Place> end) {}
}
