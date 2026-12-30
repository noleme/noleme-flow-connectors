package com.noleme.flow.connect.module.description;

import com.noleme.flow.connect.module.type.Kind;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;

/**
 * What a UI needs to offer a type of step.
 *
 * @param settings a JSON schema
 * @param options what else a step of that type can have, among {@code maxParallelism}, {@code nonFatal} and {@code with}
 * @param connection the type of the connection that it uses, if any
 */
public record TypeDescription(
    String type,
    String description,
    Kind kind,
    List<Input> inputs,
    List<Output> outputs,
    JsonNode settings,
    List<String> options,
    Optional<String> connection
) {
    /**
     * @param accepts the classes of the outputs that can go there, among those of all the types
     * @param isSetting whether the setting of the same name gives it a value when nothing is linked to it. It can't have both
     */
    public record Input(String name, Class<?> type, List<Class<?>> accepts, boolean isSetting) {}

    public record Output(String name, Class<?> type) {}
}
