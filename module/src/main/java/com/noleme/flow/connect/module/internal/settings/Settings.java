package com.noleme.flow.connect.module.internal.settings;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.Secret;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The settings of a step, once read.
 */
public sealed interface Settings<C extends Record>
{
    record Read<C extends Record>(C value) implements Settings<C> {}

    /** @param problems all that is wrong with them, without the step or the connection that has them */
    record Refused<C extends Record>(List<Problem> problems) implements Settings<C> {}

    /**
     * @param config may be null
     */
    static <C extends Record> Settings<C> read(Class<C> type, ObjectNode config)
    {
        return read(Setting.of(type), config, settings -> Formats.JSON.treeToValue(settings, type));
    }

    /**
     * @param config may be null
     * @param reader is given all that is written, with the defaults, once nothing is wrong with each of them. What it throws is told as what is wrong with the whole
     */
    static <C extends Record> Settings<C> read(List<Setting> all, ObjectNode config, Function<ObjectNode, C> reader)
    {
        /* A copy, to have the defaults */
        var settings = config == null ? Formats.JSON.createObjectNode() : config.deepCopy();
        var problems = new ArrayList<Problem>();
        checkAll(all, settings, "", problems);
        if (!problems.isEmpty())
            return new Refused<>(List.copyOf(problems));
        try {
            return new Read<>(reader.apply(settings));
        }
        catch (JacksonException e) {
            return refused(pathOf(e), e.getCause() == null ? e.getOriginalMessage() : e.getCause().getMessage());
        }
        catch (RuntimeException e) {
            return refused(Optional.empty(), e.getMessage());
        }
    }

    private static <C extends Record> Settings<C> refused(Optional<String> path, String message)
    {
        return new Refused<>(List.of(new Problem(Optional.empty(), path, String.valueOf(message).lines().findFirst().orElse(""))));
    }

    private static void check(Type type, JsonNode value, String path, List<Problem> problems)
    {
        switch (type) {
            case ParameterizedType map when map.getRawType() == Map.class && value.isObject() ->
                value.properties().forEach(entry -> checkInside(map.getActualTypeArguments()[1], entry.getValue(), path + "." + entry.getKey(), problems));
            case ParameterizedType list when list.getRawType() != Map.class && value.isArray() -> {
                for (int i = 0; i < value.size(); i++)
                    checkInside(list.getActualTypeArguments()[0], value.get(i), path + "[" + i + "]", problems);
            }
            case Class<?> record when record.isRecord() && value instanceof ObjectNode object -> checkAll(Setting.of(record), object, path, problems);
            case Class<?> known when Choice.of(known).isPresent() && value instanceof ObjectNode object -> checkChoice(Choice.of(known).get(), object, path, problems);
            /* What is written there may be the secret itself: it isn't told */
            case Class<?> known when known == Secret.class -> problems.add(new Problem(Optional.empty(), Optional.of(path), "takes the name of a secret, as in { secret: NAME }"));
            default -> {
                if (!isReadable(type, value))
                    problems.add(new Problem(Optional.empty(), Optional.of(path), "takes " + words(Schemas.of(type)) + ", and is given " + (value.isString() ? value.asString() : value)));
            }
        }
    }

    private static void checkChoice(Choice choice, ObjectNode settings, String path, List<Problem> problems)
    {
        var name = settings.path(choice.by()).asString("");
        var record = choice.records().get(name);
        if (record == null)
        {
            var names = String.join(", ", choice.records().keySet());
            problems.add(new Problem(Optional.empty(), Optional.of(path + "." + choice.by()), name.isEmpty() ? "is missing: it's one of " + names : "takes one of " + names + ", and is given " + name));
            return;
        }
        /* It isn't one of the settings of the record */
        settings.remove(choice.by());
        checkAll(Setting.of(record), settings, path, problems);
        settings.put(choice.by(), name);
    }

    private static void checkInside(Type type, JsonNode value, String path, List<Problem> problems)
    {
        if (value.isNull())
            problems.add(new Problem(Optional.empty(), Optional.of(path), "is empty"));
        else
            check(type, value, path, problems);
    }

    private static void checkAll(List<Setting> all, ObjectNode settings, String path, List<Problem> problems)
    {
        var prefix = path.isEmpty() ? "" : path + ".";
        var known = all.stream().map(Setting::inFiles).collect(Collectors.toSet());
        settings.propertyNames().stream()
            .filter(name -> !known.contains(name))
            .forEach(name -> problems.add(new Problem(Optional.empty(), Optional.of(prefix + name), "isn't one of the settings")))
        ;
        for (var setting : all)
        {
            var name = setting.inFiles();
            var optional = setting.optional();
            if (!settings.hasNonNull(name))
                setting.byDefault().ifPresent(value -> settings.set(name, value));
            if (settings.hasNonNull(name))
            {
                int before = problems.size();
                check(optional.orElse(setting.type()), settings.get(name), prefix + name, problems);
                if (problems.size() == before)
                    setting.limits()
                        .filter(limits -> !isWithin(limits, settings.get(name)))
                        .ifPresent(limits -> problems.add(new Problem(Optional.empty(), Optional.of(prefix + name), "takes " + words(limits) + ", and is given " + settings.get(name).asString())))
                    ;
            }
            else if (optional.isEmpty())
                problems.add(new Problem(Optional.empty(), Optional.of(prefix + name), "is missing"));
        }
    }

    private static boolean isReadable(Type type, JsonNode value)
    {
        /* Jackson makes one of a number, or of an empty text */
        if (type == char.class || type == Character.class)
            return value.isString() && value.asString().length() == 1;
        try {
            Formats.JSON.treeToValue(value, Formats.JSON.constructType(type));
            return true;
        }
        catch (JacksonException _) {
            return false;
        }
    }

    private static boolean isWithin(Limits limits, JsonNode value)
    {
        var number = new BigDecimal(value.asString());
        return number.compareTo(BigDecimal.valueOf(limits.min())) >= 0 && number.compareTo(BigDecimal.valueOf(limits.max())) <= 0;
    }

    private static String words(Limits limits)
    {
        if (limits.max() == Long.MAX_VALUE)
            return limits.min() + " or more";
        return limits.min() == Long.MIN_VALUE ? limits.max() + " or less" : limits.min() + " to " + limits.max();
    }

    /** What a value of this schema is. */
    static String words(JsonNode schema)
    {
        if (schema.has("enum"))
            return "one of " + schema.get("enum").valueStream().map(JsonNode::asString).collect(Collectors.joining(", "));
        if (schema.path("maxLength").asInt() == 1)
            return "one character";
        return switch (schema.path("format").asString(schema.get("type").asString())) {
            case "integer" -> "a whole number";
            case "number" -> "a number" + range(schema);
            case "boolean" -> "true or false";
            case "array" -> "a list";
            case "object" -> "settings of its own";
            case "date" -> "a date such as 2026-12-25";
            case "date-time" -> "a time such as 2026-12-25T08:30:00Z";
            case "duration" -> "a duration such as PT1M30S";
            case "uri" -> "an address";
            default -> "a text";
        };
    }

    private static String range(JsonNode schema)
    {
        var least = schema.path("minimum");
        var most = schema.path("maximum");
        if (least.isMissingNode())
            return most.isMissingNode() ? "" : " up to " + most.asString();
        return most.isMissingNode() ? " from " + least.asString() : " from " + least.asString() + " to " + most.asString();
    }

    private static Optional<String> pathOf(JacksonException e)
    {
        var path = new StringBuilder();
        for (var reference : e.getPath())
        {
            if (reference.getPropertyName() == null)
                path.append('[').append(reference.getIndex()).append(']');
            else
                path.append(path.isEmpty() ? "" : ".").append(reference.getPropertyName());
        }
        return Optional.of(path.toString()).filter(some -> !some.isEmpty());
    }
}
