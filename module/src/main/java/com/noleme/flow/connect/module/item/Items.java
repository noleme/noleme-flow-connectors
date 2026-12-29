package com.noleme.flow.connect.module.item;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.internal.Services;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.regex.Pattern;

/**
 * What goes through a flow is of any class: these read it as JSON, for the steps that take anything.
 */
public final class Items
{
    /** Reads JSON with its numbers as they are written, for an amount to stay what it was. */
    public static final ObjectReader EXACT = Formats.JSON.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private static final Pattern INDEX = Pattern.compile("\\d{1,9}");
    /* Those next to this class: the thread that first comes here may have any class loader */
    private static final List<RowsReader> TABLES = Services.all(ServiceLoader.load(RowsReader.class, Items.class.getClassLoader()));

    private Items() {}

    /** A table is the list of its rows. */
    public static JsonNode json(Object item)
    {
        return Formats.JSON.valueToTree(rows(item).<Object>map(Rows::all).orElse(item));
    }

    /** The rows of a table. Empty for anything else, a list included. */
    public static Optional<Rows> rows(Object value)
    {
        return TABLES.stream().flatMap(reader -> reader.read(value).stream()).findFirst();
    }

    /** What a list has, or the rows of a table. Anything else is alone. */
    public static Collection<?> each(Object value)
    {
        return value instanceof Collection<?> all ? all : rows(value).<Collection<?>>map(Rows::all).orElseGet(() -> List.of(value));
    }

    /** Its fields, by name. One that has none, such as a text, is the field {@code value}. */
    public static ObjectNode fields(Object item)
    {
        return json(item) instanceof ObjectNode fields ? fields : Formats.JSON.createObjectNode().set("value", json(item));
    }

    /** What a text of JSON has, for the steps of any module. */
    public static Object read(String json)
    {
        return plain(EXACT.readTree(json));
    }

    /** What a text of JSON has, as Java has it, with its fields in their order. */
    public static Map<String, Object> map(String json)
    {
        return Formats.JSON.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
    }

    /** The same, for a list. */
    public static List<Object> list(String json)
    {
        return Formats.JSON.readValue(json, new TypeReference<List<Object>>() {});
    }

    /** What a list has, as a file would have it: a date is a text there, and an item is its fields. */
    public static Collection<Object> asList(Collection<?> items)
    {
        return json(items).valueStream().map(Items::plain).toList();
    }

    /** The same, with each item as a text. */
    public static Collection<String> asTexts(Collection<?> items)
    {
        return json(items).valueStream().map(item -> item.isValueNode() ? item.asString() : item.toString()).toList();
    }

    /** Its fields as Java has them: a text, a number, true, false or null. What is nested stays as JSON. */
    public static Map<String, Object> values(Object item)
    {
        var values = new LinkedHashMap<String, Object>();
        fields(item).properties().forEach(field -> values.put(field.getKey(), valueOf(field.getValue())));
        return values;
    }

    private static Object valueOf(JsonNode value)
    {
        return switch (value.getNodeType()) {
            case NULL -> null;
            case BOOLEAN -> value.booleanValue();
            case NUMBER -> value.isIntegralNumber() && value.canConvertToLong() ? (Object) value.longValue() : value.decimalValue();
            case STRING -> value.stringValue();
            default -> value;
        };
    }

    /**
     * The fields of both. Nothing is lost: one of the other that has the name of one of the first, and another value, is
     * told as {@code other_name}, then as {@code other_other_name} for a third.
     */
    public static ObjectNode merged(ObjectNode one, ObjectNode other)
    {
        var both = Formats.JSON.createObjectNode().setAll(one);
        other.properties().forEach(field -> {
            if (!both.has(field.getKey()))
                both.set(field.getKey(), field.getValue());
            else if (!both.get(field.getKey()).equals(field.getValue()))
            {
                var name = "other_" + field.getKey();
                while (both.has(name) && !both.get(name).equals(field.getValue()))
                    name = "other_" + name;
                both.set(name, field.getValue());
            }
        });
        return both;
    }

    /** A text and bytes as they are, and anything else as JSON. */
    public static byte[] bytes(Object item)
    {
        return switch (item) {
            case byte[] bytes -> bytes;
            case String text -> text.getBytes(StandardCharsets.UTF_8);
            default -> json(item).toString().getBytes(StandardCharsets.UTF_8);
        };
    }

    /** What the steps of any module know: a text rather than a node of one, and a list rather than an array. */
    public static Object plain(JsonNode value)
    {
        return switch (value.getNodeType()) {
            case STRING -> value.stringValue();
            case NUMBER -> value.numberValue();
            case BOOLEAN -> value.booleanValue();
            case ARRAY -> value.valueStream().toList();
            default -> value;
        };
    }

    /** @param path such as {@code customer}, {@code customer.name} for one that is inside another, or {@code tags.0} for the first of a list */
    public static Optional<JsonNode> field(Object item, String path)
    {
        JsonNode value = fields(item);
        for (var name : path.split("\\."))
            value = value.isArray() && INDEX.matcher(name).matches() ? value.path(Integer.parseInt(name)) : value.path(name);
        return value.isMissingNode() || value.isNull() ? Optional.empty() : Optional.of(value);
    }

    /** What compares two items. As a text: a file has 12 where a database has the number. */
    public static Optional<String> key(Object item, String path)
    {
        return field(item, path).map(key -> key.isValueNode() ? key.asString() : key.toString());
    }

    public static String requireKey(Object item, String path)
    {
        return key(item, path).orElseThrow(() -> new IllegalArgumentException("the item has no value in the field " + path + ": " + json(item)));
    }
}
