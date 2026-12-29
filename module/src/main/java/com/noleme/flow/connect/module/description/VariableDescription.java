package com.noleme.flow.connect.module.description;

import tools.jackson.databind.JsonNode;

/**
 * What a UI needs to offer a variable, to any setting that takes its values.
 *
 * @param name what is between the braces, such as {@code now.date}
 * @param schema a JSON schema of its values
 * @param example one of them, as a text
 */
public record VariableDescription(String name, String description, JsonNode schema, String example) {}
