package com.noleme.flow.connect.module.internal.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.internal.settings.Schemas;
import com.noleme.flow.connect.module.internal.settings.Settings;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.Multiline;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What a step asks each run for: these are its settings.
 */
public sealed interface FlowInput
{
    String KEY = "The name of the input";
    String DEFAULT = "The value used when a run doesn't provide one";
    String EXAMPLE = "An example shown in the empty field";
    String DESCRIPTION = "Help text shown when starting a run";

    String key();
    Optional<?> byDefault();

    /** One of its values, that a run doesn't take by itself. */
    Optional<?> example();

    Optional<String> description();

    /** What it can be linked to, when its flow is a step of another. */
    default Class<?> taken()
    {
        return String.class;
    }

    /** The type of its values, with what limits them, as a JSON schema. */
    ObjectNode type();

    /**
     * @param written as someone typed it
     * @return empty if it isn't one of its values
     */
    Optional<?> read(String written);

    /**
     * What a step whose flow has this input says of it, as someone would type it.
     *
     * @param config the settings of that step, which may be null
     * @return empty if it's blank or missing, which is the same as for a run
     */
    default Optional<String> writtenIn(ObjectNode config)
    {
        return Optional.ofNullable(config)
            .map(settings -> settings.get(this.key()))
            .filter(value -> !value.isNull())
            .map(value -> value.isValueNode() ? value.asString() : value.toString())
            .filter(text -> !text.isBlank())
        ;
    }

    /** What a step gives, as someone would type it. */
    default String written(Object value)
    {
        return value instanceof Collection<?> list ? Items.json(list).toString() : String.valueOf(value);
    }

    /** What to tell of a text that isn't one of its values. */
    default String refusal(String written)
    {
        return "takes " + Settings.words(this.type()) + ", but got " + written;
    }

    /** What a form needs to ask for it, as a JSON schema. */
    default ObjectNode schema()
    {
        var schema = this.type();
        this.description().ifPresent(words -> schema.put("description", words));
        this.byDefault().ifPresent(value -> schema.set("default", Formats.JSON.valueToTree(value)));
        this.example().ifPresent(value -> schema.putArray("examples").add(Formats.JSON.<JsonNode>valueToTree(value)));
        return schema;
    }

    record Line(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription(DEFAULT) @JsonProperty("default") Optional<String> byDefault,
        @JsonPropertyDescription(EXAMPLE) Optional<String> example,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        @Override
        public ObjectNode type()
        {
            return Schemas.of(String.class);
        }

        @Override
        public Optional<String> read(String written)
        {
            return Optional.of(written);
        }
    }

    record Text(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription(DEFAULT) @JsonProperty("default") @Multiline Optional<String> byDefault,
        @JsonPropertyDescription(EXAMPLE) Optional<String> example,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        @Override
        public ObjectNode type()
        {
            return Schemas.of(String.class).put("format", Schemas.MULTILINE);
        }

        @Override
        public Optional<String> read(String written)
        {
            return Optional.of(written);
        }
    }

    record Number(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription(DEFAULT) @JsonProperty("default") Optional<BigDecimal> byDefault,
        @JsonPropertyDescription(EXAMPLE) Optional<BigDecimal> example,
        @JsonPropertyDescription("The minimum value") Optional<BigDecimal> min,
        @JsonPropertyDescription("The maximum value") Optional<BigDecimal> max,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        public Number
        {
            if (byDefault.isPresent() && !isWithin(byDefault.get(), min, max))
                throw new IllegalArgumentException("its default " + byDefault.get().toPlainString() + " is outside its limits");
        }

        /** A step may count with an {@code Integer}, and another with a {@code BigDecimal}. */
        @Override
        public Class<?> taken()
        {
            return java.lang.Number.class;
        }

        @Override
        public ObjectNode type()
        {
            var schema = Schemas.of(BigDecimal.class);
            this.min.ifPresent(least -> schema.put("minimum", least));
            this.max.ifPresent(most -> schema.put("maximum", most));
            return schema;
        }

        @Override
        public Optional<BigDecimal> read(String written)
        {
            try {
                return Optional.of(new BigDecimal(written.strip())).filter(number -> isWithin(number, this.min, this.max));
            }
            catch (NumberFormatException _) {
                return Optional.empty();
            }
        }

        private static boolean isWithin(BigDecimal number, Optional<BigDecimal> min, Optional<BigDecimal> max)
        {
            return min.stream().allMatch(least -> number.compareTo(least) >= 0) && max.stream().allMatch(most -> number.compareTo(most) <= 0);
        }
    }

    record Date(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription(DEFAULT) @JsonProperty("default") Optional<LocalDate> byDefault,
        @JsonPropertyDescription(EXAMPLE) Optional<LocalDate> example,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        @Override
        public Class<?> taken()
        {
            return LocalDate.class;
        }

        @Override
        public ObjectNode type()
        {
            return Schemas.of(LocalDate.class);
        }

        @Override
        public Optional<LocalDate> read(String written)
        {
            try {
                return Optional.of(LocalDate.parse(written.strip()));
            }
            catch (DateTimeException _) {
                return Optional.empty();
            }
        }
    }

    record Choice(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription("The values to choose from") List<String> choices,
        @JsonPropertyDescription(DEFAULT) @JsonProperty("default") Optional<String> byDefault,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        public Choice
        {
            choices = List.copyOf(choices);
            if (choices.isEmpty())
                throw new IllegalArgumentException("there is nothing to choose from");
            if (byDefault.isPresent() && !choices.contains(byDefault.get()))
                throw new IllegalArgumentException("its default " + byDefault.get() + " isn't one of its choices");
        }

        /** They are all shown. */
        @Override
        public Optional<String> example()
        {
            return Optional.empty();
        }

        @Override
        public ObjectNode type()
        {
            var schema = Schemas.of(String.class);
            this.choices.forEach(schema.putArray("enum")::add);
            return schema;
        }

        @Override
        public Optional<String> read(String written)
        {
            return Optional.of(written).filter(this.choices::contains);
        }
    }

    /** A box to tick: one that nobody ticks is a value too. */
    record Flag(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription(DEFAULT) @JsonProperty(value = "default", defaultValue = "false") boolean isTicked,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        @Override
        public Optional<Boolean> byDefault()
        {
            return Optional.of(this.isTicked);
        }

        @Override
        public Optional<Boolean> example()
        {
            return Optional.empty();
        }

        @Override
        public Class<?> taken()
        {
            return Boolean.class;
        }

        @Override
        public ObjectNode type()
        {
            return Schemas.of(boolean.class);
        }

        @Override
        public Optional<Boolean> read(String written)
        {
            return switch (written.strip()) {
                case "true" -> Optional.of(true);
                case "false" -> Optional.of(false);
                default -> Optional.empty();
            };
        }
    }

    /** Any value, with its fields if it has some. */
    record Json(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription(DEFAULT) @JsonProperty("default") Optional<Object> byDefault,
        @JsonPropertyDescription(EXAMPLE) Optional<Object> example,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        public Json
        {
            byDefault = byDefault.map(value -> Items.plain(Items.json(value)));
            example = example.map(value -> Items.plain(Items.json(value)));
        }

        @Override
        public Class<?> taken()
        {
            return Object.class;
        }

        @Override
        public ObjectNode type()
        {
            return Schemas.of(Object.class).put("format", Schemas.JSON);
        }

        @Override
        public Optional<Object> read(String written)
        {
            try {
                return Optional.of(Items.EXACT.readTree(written)).filter(value -> !value.isNull()).map(Items::plain);
            }
            catch (JacksonException _) {
                return Optional.empty();
            }
        }

        /** A text is one of its values: it isn't read as JSON. */
        @Override
        public String written(Object value)
        {
            return Items.json(value).toString();
        }

        @Override
        public String refusal(String written)
        {
            return "takes a value in JSON, where a text is in double quotes";
        }
    }

    record Many(
        @JsonPropertyDescription(KEY) String key,
        @JsonPropertyDescription("How items are read. `TEXT` keeps each one as written. `JSON` accepts numbers, quoted text, objects or any other JSON value") @JsonProperty(defaultValue = "TEXT") Of of,
        @JsonPropertyDescription(DEFAULT) @JsonProperty("default") Optional<List<Object>> byDefault,
        @JsonPropertyDescription(EXAMPLE) Optional<List<Object>> example,
        @JsonPropertyDescription(DESCRIPTION) Optional<String> description
    ) implements FlowInput
    {
        public enum Of { TEXT, JSON }

        public Many
        {
            var items = of;
            byDefault = byDefault.map(list -> itemsOf(items, Items.json(list).valueStream()));
            example = example.map(list -> itemsOf(items, Items.json(list).valueStream()));
        }

        @Override
        public Class<?> taken()
        {
            return Collection.class;
        }

        @Override
        public ObjectNode type()
        {
            return Formats.JSON.createObjectNode().put("type", "array").set("items", Schemas.of(this.of == Of.TEXT ? String.class : Object.class));
        }

        /** A list in JSON, or an item per line: a form has the lines, and a flow that has this one as a step has the list. */
        @Override
        public Optional<List<Object>> read(String written)
        {
            var isList = written.strip().startsWith("[");
            try {
                return Optional.of(itemsOf(this.of, isList ? Items.EXACT.readTree(written).valueStream() : this.lines(written)));
            }
            catch (JacksonException _) {
                /* A text can start as a list does */
                return this.of == Of.TEXT ? Optional.of(itemsOf(this.of, this.lines(written))) : Optional.empty();
            }
        }

        @Override
        public String refusal(String written)
        {
            return "takes values in JSON, as a list or one per line";
        }

        private Stream<JsonNode> lines(String written)
        {
            return switch (this.of) {
                case TEXT -> written.lines().map(String::strip).filter(line -> !line.isEmpty()).map(Items::json);
                case JSON -> Items.EXACT.forType(JsonNode.class).<JsonNode>readValues(written).readAll().stream();
            };
        }

        private static List<Object> itemsOf(Of of, Stream<JsonNode> values)
        {
            return values.<Object>map(value -> switch (of) {
                case TEXT -> value.isValueNode() ? value.asString() : value.toString();
                case JSON -> Items.plain(value);
            }).toList();
        }
    }
}
