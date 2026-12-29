package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.internal.settings.Setting;
import com.noleme.flow.connect.module.internal.step.Arguments;
import com.noleme.flow.connect.module.internal.step.MadeClass;
import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Writes values as the Java that makes them. Those of the settings of a step are written with the inputs that they name.
 */
final class JavaValues
{
    private final JavaTypes types;
    private final NamedInputs named;

    /* What Map.of takes */
    private static final int MOST_IN_A_MAP = 10;

    /** @param name what the constructor calls it */
    record Argument(String name, String value) {}

    JavaValues(JavaTypes types, NamedInputs named)
    {
        this.types = types;
        this.named = named;
    }

    /** One that isn't a setting of the step. */
    String of(Object value)
    {
        return this.of(value, Object.class, "");
    }

    /**
     * @param type that of the setting
     * @param path where it is in the step
     * @throws IllegalArgumentException if it can't be written
     */
    String of(Object value, Type type, String path)
    {
        if (value instanceof Optional<?> maybe)
            return this.types.name(Optional.class) + maybe.map(some -> ".of(" + this.of(some, inside(type), path) + ")").orElse(".empty()");
        return this.named.at(path, type).orElseGet(() -> switch (value) {
            case String text -> text(text);
            case Character one -> one == '\'' ? "'\\''" : one == '"' ? "'\"'" : "'" + quoted(one.toString()) + "'";
            case Boolean _, Integer _ -> value.toString();
            case Long many -> many + "L";
            case Double number when Double.isFinite(number) -> number.toString();
            case BigDecimal exact -> "new " + this.types.name(BigDecimal.class) + "(\"" + exact + "\")";
            case Enum<?> one -> this.types.name(one.getDeclaringClass()) + "." + one.name();
            case List<?> all when all.stream().allMatch(one -> one != null) -> this.types.name(List.class) + IntStream.range(0, all.size())
                .mapToObj(i -> this.of(all.get(i), inside(type), path + "[" + i + "]"))
                .collect(Collectors.joining(", ", ".of(", ")"));
            case URI address -> this.types.name(URI.class) + ".create(" + text(address.toString()) + ")";
            case Path file -> this.types.name(Path.class) + ".of(" + text(file.toString()) + ")";
            case Duration time -> this.duration(time);
            case LocalDate day -> this.types.name(LocalDate.class) + ".parse(\"" + day + "\")";
            case Record record -> this.ofRecord(record, path.isEmpty() ? "" : path + ".");
            case null, default -> throw new IllegalArgumentException("has a value that can't be written in Java yet: " + value);
        });
    }

    private String ofRecord(Record record, String prefix)
    {
        var parts = record.getClass().getRecordComponents();
        var settings = Setting.of(record.getClass());
        if (Setting.usualOf(record.getClass()).filter(record::equals).isPresent() && settings.stream().noneMatch(setting -> this.named.isUnder(prefix + setting.inFiles())))
            return this.types.name(record.getClass()) + "." + Setting.DEFAULT;
        return make(this.types, record.getClass(), IntStream.range(0, parts.length).mapToObj(i -> this.argument(settings.get(i), Setting.valueOf(record, parts[i]), prefix)).toList());
    }

    /** @param prefix where the settings are in the step */
    private Argument argument(Setting setting, Object value, String prefix)
    {
        return new Argument(setting.name(), this.of(value, setting.type(), setting.isUnwrapped() ? "" : prefix + setting.inFiles()));
    }

    /** The type of what is in a list, or in what may be left out. */
    private static Type inside(Type type)
    {
        return type instanceof ParameterizedType generic ? generic.getActualTypeArguments()[0] : Object.class;
    }

    /** One that isn't of a class in particular: what has fields is written as JSON, for them to stay in their order. */
    String ofAny(Object value, Type type, String path)
    {
        if (!hasFields(value))
            return this.of(value, type, path);
        return this.named.at(path, type).orElseGet(() -> this.types.name(Items.class) + switch (value) {
            case List<?> all -> ".list(" + text(all.stream().map(one -> "  " + Formats.JSON.writeValueAsString(one)).collect(Collectors.joining(",\n", "[\n", "\n]\n"))) + ")";
            default -> ".map(" + text(Formats.JSON.writeValueAsString(value) + "\n") + ")";
        });
    }

    private static boolean hasFields(Object value)
    {
        return value instanceof Map<?, ?> || value instanceof JsonNode || value instanceof List<?> all && all.stream().anyMatch(one -> one == null || hasFields(one));
    }

    /**
     * {@code new}, the class of a step or of what goes around it, and its settings.
     *
     * @param prefix where they are in the step
     * @param client what has what its module needs, for one that takes it
     */
    String make(MadeClass made, Arguments settings, String prefix, Supplier<String> client)
    {
        return make(this.types, made.constructor().getDeclaringClass(), IntStream.range(0, settings.values().size())
            /* The class has the same constructor without the inputs */
            .filter(i -> made.parameters().get(i).inputsOf().isEmpty() || !Optional.of(Map.of()).equals(settings.values().get(i)))
            .mapToObj(i -> {
                var setting = made.parameters().get(i);
                if (!setting.inputsOf().isEmpty())
                    return new Argument(setting.name(), this.inputs(setting.inputsOf().stream().map(prefix::concat).toList(), (Map<?, ?>) settings.values().get(i).orElseThrow()));
                return settings.values().get(i).map(value -> this.argument(setting, value, prefix)).orElseGet(() -> new Argument(setting.name(), client.get()));
            })
            .toList())
        ;
    }

    /** @param paths where the settings that name them are */
    private String inputs(List<String> paths, Map<?, ?> inputs)
    {
        if (inputs.size() > MOST_IN_A_MAP)
            throw new IllegalArgumentException("names more than " + MOST_IN_A_MAP + " inputs in " + String.join(", ", paths) + ", which can't be written in Java yet");
        return this.types.name(Map.class) + inputs.keySet().stream()
            .map(String::valueOf)
            .map(key -> text(key) + ", " + this.named.apart(paths.stream().map(path -> path + "." + key).toList(), key))
            .collect(Collectors.joining(", ", ".of(", ")"));
    }

    /**
     * {@code new}, a class, and what its constructor takes. A few arguments are on one line. Otherwise each has its own, with its name.
     */
    static String make(JavaTypes types, Class<?> type, List<Argument> arguments)
    {
        var start = "new " + types.name(type) + (type.getTypeParameters().length > 0 ? "<>" : "") + "(";
        if (arguments.size() <= JavaStyle.DEFAULT.mostUnnamed())
            return start + arguments.stream().map(Argument::value).collect(Collectors.joining(", ")) + ")";
        return start + "\n" + IntStream.range(0, arguments.size())
            .mapToObj(i -> indented(arguments.get(i).value()) + (i < arguments.size() - 1 ? "," : "") + " // " + arguments.get(i).name() + "\n")
            .collect(Collectors.joining()) + ")"
        ;
    }

    /** Every line a step further. */
    static String indented(String code)
    {
        return ("\n" + code).replace("\n", "\n    ").substring(1);
    }

    /** A text of several lines is a block. Its end is escaped, since the block ends on a line of its own. */
    static String text(String text)
    {
        if (!text.contains("\n"))
            return "\"" + quoted(text) + "\"";
        var lines = Arrays.stream(text.split("\n", -1)).map(line -> quoted(line).replace("\\\"", "\"").replace("\"\"\"", "\\\"\\\"\\\"").replaceAll(" $", "\\\\s")).collect(Collectors.joining("\n"));
        return "\"\"\"\n" + lines + (text.endsWith("\n") ? "" : "\\\n") + "\"\"\"";
    }

    /** Escaped as in JSON, which Java reads in the same way. */
    private static String quoted(String text)
    {
        var json = Formats.JSON.writeValueAsString(text);
        return json.substring(1, json.length() - 1);
    }

    private String duration(Duration time)
    {
        var name = this.types.name(Duration.class);
        if (time.toNanosPart() % 1_000_000 != 0)
            return name + ".parse(\"" + time + "\")";
        if (time.toMillisPart() != 0)
            return name + ".ofMillis(" + time.toMillis() + ")";
        if (time.toSecondsPart() != 0 || time.isZero())
            return name + ".ofSeconds(" + time.toSeconds() + ")";
        if (time.toMinutesPart() != 0)
            return name + ".ofMinutes(" + time.toMinutes() + ")";
        return time.toHoursPart() != 0 ? name + ".ofHours(" + time.toHours() + ")" : name + ".ofDays(" + time.toDays() + ")";
    }
}
