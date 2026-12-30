package com.noleme.flow.connect.module.description;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;

/**
 * What a run has to be given.
 *
 * @param schema a JSON schema of its value, for a form to ask for it. Without a {@code default}, it has to be given
 * @param step the one that asks for it, or the first of them
 * @param takenBy the settings that name it, in the order of the steps, whether or not these are linked to it
 */
public record RunInput(String key, JsonNode schema, String step, List<Taker> takenBy)
{
    /** What a program gives it in JSON, as someone would type it for {@link com.noleme.flow.connect.module.graph.Checked#forRun}. */
    public String written(JsonNode value)
    {
        return value.isString() && this.schema.has("type") ? value.stringValue() : value.toString();
    }

    /**
     * @param setting where it is in the step, as a problem tells it: {@code first}, or {@code with.resilience.retry.attempts}
     * @param input the input of the step that it gives a value to, if the step is a flow
     */
    public record Taker(String step, String setting, Optional<String> input) {}
}
