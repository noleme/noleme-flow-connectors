package com.noleme.flow.playground.engine.activation.value;

import tools.jackson.databind.JsonNode;

import java.util.Collection;
import java.util.Map;

/**
 * Where the values that the runs kept are. What is known of each, such as the step that kept it, stays with the run: this only has
 * what can be large. It can be another place than the database that has the runs, such as an object storage with an object for each
 * value: nothing here asks that they are written, or deleted, together.
 */
public interface ValueStore
{
    Room room();

    /**
     * Called once the run is over, before anyone is told so. If it fails, it is called again with the same values, a few times: then the run fails.
     *
     * @param values by their names in the run, such as {@code results/totals}
     */
    void keep(String activation, Map<String, JsonNode> values);

    /** By the same names. */
    Map<String, JsonNode> find(String activation);

    /** Called once the runs themselves are deleted. */
    void forget(Collection<String> activations);

    /**
     * How much it takes of a value. The rest is left out before it comes here, and the run tells it.
     *
     * @param items of a list, or rows of a table
     * @param drawn of a list of charts, each of which can have thousands of rows
     * @param bytes of its JSON
     */
    record Room(int items, int drawn, int bytes) {}
}
