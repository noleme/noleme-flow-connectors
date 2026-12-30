package com.noleme.flow.playground.module.chart;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.module.chart.Chart.Borders;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The areas of the maps: what each can be called in a table. Their shapes are in the page, and {@code webui/borders/make.mjs} makes both.
 */
final class BorderAreas
{
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");
    private static final Pattern BETWEEN_WORDS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Map<Borders, Map<String, Area>> AREAS = Map.of(
        Borders.COUNTRIES, read("countries"),
        Borders.FRENCH_DEPARTMENTS, read("french-departments")
    );

    private BorderAreas() {}

    /** Whatever its case and its accents: {@code cotes d'armor} is {@code Côtes-d'Armor}. */
    static Optional<Area> find(Borders borders, Object value)
    {
        return Optional.ofNullable(AREAS.get(borders).get(plain(textOf(value))));
    }

    /** As the page has it: a file of numbers may have 35.0. */
    static String textOf(Object value)
    {
        return switch (value) {
            case Double number when number == Math.rint(number) -> String.valueOf(number.longValue());
            case JsonNode node when node.isValueNode() -> node.asString();
            default -> value.toString();
        };
    }

    static String nameOf(Borders borders)
    {
        return switch (borders) {
            case COUNTRIES -> "country";
            case FRENCH_DEPARTMENTS -> "French department";
        };
    }

    private static Map<String, Area> read(String file)
    {
        try (InputStream content = BorderAreas.class.getResourceAsStream("/borders/" + file + ".json")) {
            var byName = new HashMap<String, Area>();
            for (var area : Formats.JSON.readValue(content.readAllBytes(), new TypeReference<List<Area>>() {}))
                Stream.concat(Stream.of(area.code(), area.name()), area.also().stream()).forEach(name -> byName.put(plain(name), area));
            return Map.copyOf(byName);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String plain(String name)
    {
        var letters = ACCENTS.matcher(Normalizer.normalize(name, Normalizer.Form.NFD)).replaceAll("");
        return BETWEEN_WORDS.matcher(letters).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
    }

    /** @param also other names and codes */
    record Area(String code, String name, List<String> also) {}
}
