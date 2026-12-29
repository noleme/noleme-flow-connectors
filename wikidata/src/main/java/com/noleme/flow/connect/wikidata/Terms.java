package com.noleme.flow.connect.wikidata;

import com.noleme.flow.connect.wikidata.Term.Entity;
import com.noleme.flow.connect.wikidata.Term.Text;
import com.noleme.flow.connect.wikidata.Term.Value;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads the terms of an answer, as Wikidata writes them.
 */
final class Terms
{
    /** The property that has the picture of an item. */
    static final String IMAGE = "P18";
    /** What the address of a file of Wikimedia Commons starts with. It gives any width. */
    static final String COMMONS = "http://commons.wikimedia.org/wiki/Special:FilePath/";

    /* The older an item is, the lower its number, and the better known it often is */
    static final Comparator<Term> ORDER = Comparator
        .comparing((Term term) -> term instanceof Value(Number number) ? new BigDecimal(number.toString()) : null, Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparing(term -> switch (term) {
            case Entity(var id) -> "%s%015d".formatted(id.charAt(0), Long.parseLong(id.substring(1)));
            case Text(var text, _) -> text;
            case Value(var value) -> value.toString();
        });

    private static final Pattern PLACE = Pattern.compile("(?i)POINT\\s*\\(\\s*(\\S+)\\s+(\\S+?)\\s*\\)");
    private static final String MIDNIGHT = "T00:00:00Z";

    private Terms() {}

    /** What each variable of a row has. One without a value isn't there. */
    static Map<String, Term> row(JsonNode written)
    {
        var row = new LinkedHashMap<String, Term>();
        written.properties().forEach(one -> termOf(one.getValue()).ifPresent(term -> row.put(one.getKey(), term)));
        return row;
    }

    /** Empty for one that is there without being known, such as the date of a birth. */
    private static Optional<Term> termOf(JsonNode written)
    {
        var value = written.path("value").asString("");
        return switch (written.path("type").asString("")) {
            case "bnode" -> Optional.empty();
            case "uri" -> value.contains("/.well-known/genid/") ? Optional.empty() : Optional.of(entityOf(value));
            default -> Optional.of(literalOf(value, written.path("datatype").asString(""), written.path("xml:lang").asString("")));
        };
    }

    private static Term entityOf(String address)
    {
        return Stream.of(Sparql.ENTITY, Sparql.PROPERTY)
            .filter(address::startsWith)
            .map(start -> address.substring(start.length()))
            .filter(id -> id.matches("[QP][1-9]\\d{0,14}"))
            .findFirst()
            .<Term>map(Entity::new)
            .orElseGet(() -> new Text(address, ""))
        ;
    }

    /** @param type the address of one of XML Schema, or of a place. A date without an hour has none */
    private static Term literalOf(String value, String type, String language)
    {
        var place = PLACE.matcher(value);
        return switch (type.substring(type.lastIndexOf('#') + 1)) {
            case "decimal", "integer", "int", "long", "double", "float" -> numberOf(value);
            case "boolean" -> new Value(Boolean.parseBoolean(value));
            case "dateTime" -> new Text(value.endsWith(MIDNIGHT) ? value.substring(0, value.length() - MIDNIGHT.length()) : value, "");
            /* One that is on the Moon starts with where its numbers are from: it stays as it is */
            case "wktLiteral" -> place.matches() ? new Value(Map.of("latitude", Double.parseDouble(place.group(2)), "longitude", Double.parseDouble(place.group(1)))) : new Text(value, "");
            default -> new Text(value, language);
        };
    }

    private static Term numberOf(String written)
    {
        try {
            var number = new BigDecimal(written).stripTrailingZeros();
            return new Value(number.scale() <= 0 && number.precision() - number.scale() <= 18 ? (Object) number.longValueExact() : number);
        }
        catch (NumberFormatException _) {
            return new Text(written, "");
        }
    }

    /** What a flow has of it: an item is there by its name. */
    static Object read(Term term, Map<String, String> names)
    {
        return switch (term) {
            case Entity(var id) -> names.getOrDefault(id, id);
            case Text(var text, _) -> text;
            case Value(var value) -> value;
        };
    }
}
