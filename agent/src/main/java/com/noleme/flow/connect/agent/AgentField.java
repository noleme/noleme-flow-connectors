package com.noleme.flow.connect.agent;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A field of what an agent extracts, or gives to a tool. It is null when the agent doesn't know it.
 */
public record AgentField(
    String name,
    @JsonPropertyDescription("The type of the field. A date is a day, without a time") @JsonProperty(defaultValue = "TEXT") Type type,
    @JsonPropertyDescription("What the field is, for the agent to find it, such as `The total with taxes, in euros`") Optional<String> description,
    @JsonPropertyDescription("The only values that a text can have, such as `positive` and `negative`") Optional<List<String>> choices,
    @JsonPropertyDescription("Returns every value as a list, instead of a single one") @JsonProperty(defaultValue = "false") boolean all
) {
    /* An amount stays what the model wrote */
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private static final TypeReference<Map<String, Object>> ITEM = new TypeReference<>() {};

    public AgentField
    {
        if (name.isBlank())
            throw new IllegalArgumentException("a field needs a name");
        choices = choices.map(List::copyOf).filter(values -> !values.isEmpty());
        if (choices.isPresent() && type != Type.TEXT)
            throw new IllegalArgumentException("only a text can have choices: " + name + " is of the type " + type);
    }

    public static AgentField of(String name, Type type, String description)
    {
        return new AgentField(name, type, Optional.of(description), Optional.empty(), false);
    }

    /** A text among a few. */
    public static AgentField ofChoices(String name, String description, String... choices)
    {
        return new AgentField(name, Type.TEXT, Optional.of(description), Optional.of(List.of(choices)), false);
    }

    /** The same, as a list of all of its values. */
    public AgentField whichIsAList()
    {
        return new AgentField(this.name, this.type, this.description, this.choices, true);
    }

    /** The JSON Schema of an item. Each field is there: a missing one would be a value that is lost without a word. */
    public static Map<String, Object> schemaOf(List<AgentField> fields)
    {
        if (fields.isEmpty())
            throw new IllegalArgumentException("fields can't be empty: they tell what to extract");
        var properties = new LinkedHashMap<String, Object>();
        fields.forEach(field -> {
            if (properties.put(field.name(), field.schema()) != null)
                throw new IllegalArgumentException("two fields are named " + field.name());
        });
        /* In the same order each time: a model reads faster what it has just read */
        var schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(properties.keySet()));
        schema.put("additionalProperties", false);
        return schema;
    }

    private Map<String, Object> schema()
    {
        var one = new LinkedHashMap<String, Object>();
        one.put("type", switch (this.type) {
            case TEXT, DATE -> "string";
            case INTEGER -> "integer";
            case NUMBER -> "number";
            case BOOLEAN -> "boolean";
        });
        if (this.type == Type.DATE)
            one.put("format", "date");
        this.choices.ifPresent(choices -> one.put("enum", choices));

        var schema = new LinkedHashMap<String, Object>();
        this.description.ifPresent(description -> schema.put("description", description));
        if (this.all)
        {
            schema.put("type", "array");
            schema.put("items", one);
        }
        else
            schema.put("anyOf", List.of(one, Map.of("type", "null")));
        return schema;
    }

    /** The item that an answer has, with its fields in their order. */
    static Map<String, Object> read(String answer, List<AgentField> fields) throws IOException
    {
        try {
            return read(Optional.ofNullable(JSON.readValue(answer, ITEM)).orElse(Map.of()), fields);
        }
        catch (JacksonException | IllegalArgumentException | DateTimeException e) {
            throw new IOException("The answer doesn't have the fields that it was asked for: " + e.getMessage(), e);
        }
    }

    /** The same fields, checked: not every API makes sure of what a model writes. */
    public static Map<String, Object> read(Map<String, Object> item, List<AgentField> fields)
    {
        var values = new LinkedHashMap<String, Object>();
        for (var field : fields)
        {
            if (!item.containsKey(field.name()))
                throw new IllegalArgumentException(field.name() + " is missing");
            values.put(field.name(), field.read(item.get(field.name())));
        }
        return Collections.unmodifiableMap(values);
    }

    private Object read(Object found)
    {
        if (!this.all)
            return found == null ? null : this.one(found);
        if (found instanceof List<?> values)
            return values.stream().map(this::one).toList();
        throw new IllegalArgumentException(this.name + " isn't a list");
    }

    private Object one(Object value)
    {
        var read = switch (this.type) {
            case TEXT -> JSON.convertValue(value, String.class);
            case INTEGER -> JSON.convertValue(value, Long.class);
            case NUMBER -> JSON.convertValue(value, BigDecimal.class);
            case BOOLEAN -> JSON.convertValue(value, Boolean.class);
            case DATE -> LocalDate.parse(String.valueOf(value));
        };
        if (this.choices.isPresent() && !this.choices.get().contains(read))
            throw new IllegalArgumentException(this.name + " can't be " + read);
        return read;
    }

    public enum Type { TEXT, INTEGER, NUMBER, BOOLEAN, DATE }
}
