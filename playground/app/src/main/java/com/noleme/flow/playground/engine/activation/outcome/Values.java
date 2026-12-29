package com.noleme.flow.playground.engine.activation.outcome;

import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.item.Rows;
import com.noleme.flow.playground.engine.activation.outcome.Outcome.Kept;
import com.noleme.flow.playground.engine.activation.value.ValueStore.Room;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Comparator;

/**
 * The values of a flow, as JSON that a page can show.
 */
public final class Values
{
    private Values() {}

    public static Kept kept(String step, Object value, Room room)
    {
        int howMany = value instanceof Collection<?> all ? all.size() : Items.rows(value).map(Rows::howMany).orElse(1);
        return new Kept(step, howMany, json(value, room), areDrawn(value), false);
    }

    public static boolean areDrawn(Object value)
    {
        return value instanceof Drawing || value instanceof Collection<?> all && !all.isEmpty() && all.stream().allMatch(Drawing.class::isInstance);
    }

    /**
     * As much of it as fits in that many bytes, once it's written as JSON: the end of its texts and of its lists is left out. The same
     * object if all of it fits.
     */
    public static JsonNode cut(JsonNode value, int bytes)
    {
        if (sizeOf(value) <= bytes)
            return value;
        return switch (value) {
            case ArrayNode all -> {
                var first = JsonNodeFactory.instance.arrayNode();
                /* Its brackets take two bytes, and each item a comma but for the last one */
                int left = bytes - 1;
                for (var item : all)
                {
                    int size = sizeOf(item) + 1;
                    if (size > left && !first.isEmpty())
                        break;
                    first.add(size > left ? cut(item, left - 1) : item);
                    left -= size;
                }
                yield first;
            }
            case ObjectNode all -> {
                /* One that is worth cutting alone, such as the rows of a chart: the rest tells how to read it */
                var largest = all.properties().stream().max(Comparator.comparingInt(field -> sizeOf(field.getValue()))).orElseThrow();
                int others = sizeOf(all) - sizeOf(largest.getValue());
                yield others < bytes / 2
                    ? JsonNodeFactory.instance.objectNode().setAll(all).set(largest.getKey(), cut(largest.getValue(), bytes - others))
                    : cut(all.toString(), bytes);
            }
            default -> cut(value.asString(), bytes);
        };
    }

    /** What a character takes depends on it: an accent has two bytes, and a quote is escaped. */
    private static JsonNode cut(String text, int bytes)
    {
        int length = text.length();
        while (true)
        {
            boolean isInTwo = length > 0 && Character.isHighSurrogate(text.charAt(length - 1));
            var part = JsonNodeFactory.instance.stringNode(text.substring(0, isInTwo ? length - 1 : length) + "…");
            int size = sizeOf(part);
            if (size <= bytes || length == 0)
                return part;
            length = (int) ((long) length * bytes / size);
        }
    }

    private static int sizeOf(JsonNode value)
    {
        return Formats.JSON.writeValueAsBytes(value).length;
    }

    public static JsonNode json(Object value, Room room)
    {
        return switch (value) {
            case null -> JsonNodeFactory.instance.nullNode();
            case byte[] bytes -> text(bytes);
            case Collection<?> all -> {
                var items = JsonNodeFactory.instance.arrayNode();
                all.stream().limit(areDrawn(all) ? room.drawn() : room.items()).map(item -> json(item, room)).forEach(items::add);
                yield items;
            }
            /* Reading it would take it from the steps that need it */
            case AutoCloseable open -> JsonNodeFactory.instance.stringNode("an open " + open.getClass().getSimpleName() + ", whose content can't be shown here");
            default -> Items.rows(value).map(rows -> json(rows.first().apply(room.items()), room)).orElseGet(() -> written(value));
        };
    }

    /** Decompressed if it has to be. */
    private static JsonNode text(byte[] bytes)
    {
        try {
            boolean isGzip = bytes.length > 1 && bytes[0] == (byte) 0x1f && bytes[1] == (byte) 0x8b;
            var content = isGzip ? FlowGzip.decompress().transform(new ByteArrayInputStream(bytes)).readAllBytes() : bytes;
            return JsonNodeFactory.instance.stringNode(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString());
        }
        catch (CharacterCodingException _) {
            return JsonNodeFactory.instance.stringNode(bytes.length + " bytes, which aren't text");
        }
        catch (Exception e) {
            return JsonNodeFactory.instance.stringNode(bytes.length + " bytes: " + e.getMessage());
        }
    }

    private static JsonNode written(Object value)
    {
        try {
            return Items.json(value);
        }
        catch (JacksonException | IllegalArgumentException _) {
            return JsonNodeFactory.instance.stringNode(value.toString());
        }
    }
}
