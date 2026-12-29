package com.noleme.flow.connect.module.internal.settings;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.Multiline;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * JSON schemas of settings. Each tells more with annotations: its {@link JsonPropertyDescription}, its {@link Limits},
 * whether it is {@link Multiline}, and what it is when a file leaves it out, with the {@code defaultValue} of {@link JsonProperty}. A record
 * with a public constant {@code DEFAULT} of its own type has all of its defaults there instead. One of several records is an interface
 * with {@link JsonTypeInfo} and {@link JsonSubTypes}, and each can have a {@link JsonClassDescription}.
 */
public final class Schemas
{
    /** The format of a text that can have several lines. */
    public static final String MULTILINE = "multiline";
    /** The format of a value that is written in JSON, whatever it is. */
    public static final String JSON = "json";

    private static final Map<Class<?>, String> INTEGERS_AND_NUMBERS = Map.of(
        int.class, "integer", Integer.class, "integer", long.class, "integer", Long.class, "integer", BigInteger.class, "integer",
        double.class, "number", Double.class, "number", BigDecimal.class, "number"
    );
    private static final Map<Class<?>, String> FORMATS = Map.of(URI.class, "uri", Duration.class, "duration", Instant.class, "date-time", LocalDate.class, "date");

    private Schemas() {}

    /**
     * @throws IllegalArgumentException if a component isn't data, such as a client
     */
    public static ObjectNode of(Type type)
    {
        return switch (type) {
            case ParameterizedType generic when generic.getRawType() == List.class || generic.getRawType() == Set.class ->
                typed("array").set("items", of(generic.getActualTypeArguments()[0]));
            case ParameterizedType generic when generic.getRawType() == Map.class && generic.getActualTypeArguments()[0] == String.class ->
                typed("object").set("additionalProperties", of(generic.getActualTypeArguments()[1]));
            /* Whatever is there */
            case Class<?> known when known == Object.class -> JsonNodeFactory.instance.objectNode();
            case Class<?> known when known == String.class || known == Path.class -> typed("string");
            case Class<?> known when known == char.class || known == Character.class -> typed("string").put("minLength", 1).put("maxLength", 1);
            case Class<?> known when known == boolean.class || known == Boolean.class -> typed("boolean");
            case Class<?> known when INTEGERS_AND_NUMBERS.containsKey(known) -> typed(INTEGERS_AND_NUMBERS.get(known));
            case Class<?> known when FORMATS.containsKey(known) -> typed("string").put("format", FORMATS.get(known));
            case Class<?> known when known.isEnum() -> ofEnum(known);
            case Class<?> known when known.isRecord() -> of(known.getSimpleName(), Setting.of(known));
            case Class<?> known when Choice.of(known).isPresent() -> ofChoice(Choice.of(known).get());
            default -> throw new IllegalArgumentException(type.getTypeName() + " isn't data that a file can hold");
        };
    }

    /** Whether JSON has no other way to write it. */
    static boolean isWrittenAsText(Type type)
    {
        return type == String.class || type == char.class || FORMATS.containsKey(type) || type instanceof Class<?> known && known.isEnum();
    }

    private static ObjectNode typed(String type)
    {
        return JsonNodeFactory.instance.objectNode().put("type", type);
    }

    private static ObjectNode ofEnum(Class<?> type)
    {
        var schema = typed("string");
        var values = schema.putArray("enum");
        for (Object value : type.getEnumConstants())
            values.add(Formats.JSON.valueToTree(value));
        return schema;
    }

    /** Each record has a setting more, which can only be its name. */
    private static ObjectNode ofChoice(Choice choice)
    {
        var schema = typed("object");
        var all = schema.putArray("oneOf");
        choice.records().forEach((name, record) -> {
            var one = of(record.getSimpleName(), Setting.of(record));
            var properties = JsonNodeFactory.instance.objectNode();
            properties.putObject(choice.by()).put("const", name);
            properties.setAll((ObjectNode) one.get("properties"));
            one.set("properties", properties);
            one.withArray("required").insert(0, choice.by());
            Optional.ofNullable(record.getAnnotation(JsonClassDescription.class)).ifPresent(words -> one.put("description", words.value()));
            all.add(one);
        });
        return schema;
    }

    /**
     * @param owner whose they are, for who has to correct one
     * @throws IllegalArgumentException if one isn't data, such as a client
     */
    public static ObjectNode of(String owner, List<Setting> settings)
    {
        var schema = typed("object").put("additionalProperties", false);
        var properties = schema.putObject("properties");
        var required = JsonNodeFactory.instance.arrayNode();
        for (var setting : settings)
        {
            var optional = setting.optional();
            var byDefault = setting.byDefault();
            try {
                var property = of(optional.orElse(setting.type()));
                setting.description().ifPresent(words -> property.put("description", words));
                setting.limits().ifPresent(limits -> limit(property, limits));
                if (setting.isMultiline())
                    property.put("format", MULTILINE);
                byDefault.ifPresent(value -> property.set("default", value));
                properties.set(setting.inFiles(), property);
            }
            catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(owner + "." + setting.name() + ": " + e.getMessage(), e);
            }
            if (optional.isEmpty() && byDefault.isEmpty())
                required.add(setting.inFiles());
        }
        if (!required.isEmpty())
            schema.set("required", required);
        return schema;
    }

    private static void limit(ObjectNode property, Limits limits)
    {
        if (!property.path("type").asString("").matches("integer|number"))
            throw new IllegalArgumentException("only a number has limits");
        if (limits.min() != Long.MIN_VALUE)
            property.put("minimum", limits.min());
        if (limits.max() != Long.MAX_VALUE)
            property.put("maximum", limits.max());
    }
}
