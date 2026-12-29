package com.noleme.flow.connect.module.description;

import tools.jackson.databind.JsonNode;

/**
 * What a UI needs to offer a type of connection.
 *
 * @param type the name of its module
 * @param settings a JSON schema
 */
public record ConnectionDescription(String type, String description, JsonNode settings) {}
