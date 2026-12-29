package com.noleme.flow.connect.module.internal.settings;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Settings that are one of several records, as in {@code { kind: cron, expression: 0 2 * * * }}. Their type is an interface, whose
 * {@link JsonTypeInfo} names the setting that tells which one it is, and whose {@link JsonSubTypes} name the records.
 *
 * @param by the setting that tells which one it is
 */
record Choice(String by, Map<String, Class<?>> records)
{
    static Optional<Choice> of(Class<?> type)
    {
        if (!type.isInterface() || !type.isAnnotationPresent(JsonTypeInfo.class) || !type.isAnnotationPresent(JsonSubTypes.class))
            return Optional.empty();
        Map<String, Class<?>> records = new LinkedHashMap<>();
        for (var one : type.getAnnotation(JsonSubTypes.class).value())
            records.put(one.name(), one.value());
        return Optional.of(new Choice(type.getAnnotation(JsonTypeInfo.class).property(), records));
    }
}
