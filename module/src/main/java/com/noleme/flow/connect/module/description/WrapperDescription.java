package com.noleme.flow.connect.module.description;

import tools.jackson.databind.JsonNode;

/**
 * What a UI needs to offer a way of calling a step, to those that have the option {@code with}.
 *
 * @param settings a JSON schema
 */
public record WrapperDescription(String wrapper, String description, JsonNode settings) {}
