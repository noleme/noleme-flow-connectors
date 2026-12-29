package com.noleme.flow.connect.wikidata;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The text of the queries. They only have what SPARQL 1.1 has, for any service with the data of Wikidata to answer them.
 */
final class Sparql
{
    static final String ENTITY = "http://www.wikidata.org/entity/";
    static final String PROPERTY = "http://www.wikidata.org/prop/direct/";

    private static final Pattern ITEM = Pattern.compile("Q[1-9]\\d*");
    private static final Pattern ID = Pattern.compile("P[1-9]\\d*");
    private static final Pattern PATH = Pattern.compile(ID + "[*+]?(/" + ID + "[*+]?)*");

    private Sparql() {}

    /** @param by what the rows are sorted by */
    record Order(String property, boolean isDescending) {}

    static String requireItem(String written)
    {
        if (!ITEM.matcher(written).matches())
            throw new IllegalArgumentException(written + " isn't the id of an item, such as Q42. A search finds it from a name");
        return written;
    }

    static String requireProperty(String written)
    {
        if (!ID.matcher(written).matches())
            throw new IllegalArgumentException(written + " isn't the id of a property, such as P31. A search finds it from a name");
        return written;
    }

    private static String requireEntity(String written)
    {
        return written.startsWith("P") ? requireProperty(written) : requireItem(written);
    }

    static String requirePath(String written)
    {
        if (!PATH.matcher(written).matches())
            throw new IllegalArgumentException(written + " isn't a property, such as P31, or several, such as P19/P625");
        return written;
    }

    /**
     * Gives the {@code item}s, the first ones by some value if there is an order.
     */
    static String find(WikidataFilter filter, Optional<Order> order, int first)
    {
        var classes = filter.is().orElse(List.of());
        var where = filter.where().orElse(List.of());
        var body = Stream.of(
            classes.isEmpty() ? Stream.<String>empty() : Stream.of("VALUES ?class { " + entities(classes) + " } ?item wdt:P31/wdt:P279* ?class ."),
            IntStream.range(0, where.size()).mapToObj(at -> "?item " + path(where.get(at).property()) + " " + where.get(at).value().map(Sparql::valueOf).orElse("?any" + at) + " ."),
            order.stream().map(by -> "?item " + path(by.property()) + " ?sorted ."),
            filter.former() ? Stream.<String>empty() : Stream.of("FILTER NOT EXISTS { ?item wdt:P576 ?ended }")
        ).flatMap(some -> some).collect(Collectors.joining("\n  "));
        return order
            .map(by -> "SELECT ?item (%s(?sorted) AS ?order) WHERE {\n  %s\n} GROUP BY ?item ORDER BY %s(?order) ?item LIMIT %d".formatted(by.isDescending() ? "MAX" : "MIN", body, by.isDescending() ? "DESC" : "ASC", first))
            .orElseGet(() -> "SELECT DISTINCT ?item WHERE {\n  %s\n} LIMIT %d".formatted(body, first))
        ;
    }

    /** Gives each {@code value} of an {@code item}, and which {@code column} it is for, by its number. */
    static String values(Collection<String> items, List<WikidataColumn> columns)
    {
        return IntStream.range(0, columns.size())
            .mapToObj(at -> "{ VALUES ?item { %s } ?item %s ?value . BIND(%d AS ?column) }".formatted(entities(items), path(columns.get(at).property()), at))
            .collect(Collectors.joining("\n  UNION\n  ", "SELECT ?item ?column ?value WHERE {\n  ", "\n}"))
        ;
    }

    /** Gives each {@code text} of an {@code item}, in one of those languages. */
    static String texts(Collection<String> items, String predicate, List<String> languages)
    {
        return "SELECT ?item ?text WHERE {\n  VALUES ?item { %s }\n  ?item %s ?text .\n  FILTER(LANG(?text) IN (%s))\n}".formatted(entities(items), predicate, languages.stream().map(Sparql::quoted).collect(Collectors.joining(", ")));
    }

    /** Gives how well each {@code item} is {@code known}, which is a number of sites. */
    static String known(Collection<String> items)
    {
        return "SELECT ?item ?known WHERE { VALUES ?item { %s } ?item wikibase:sitelinks ?known . }".formatted(entities(items));
    }

    /**
     * Gives the links {@code from} an item {@code to} another.
     *
     * @param properties those that count, or all of them if it's empty
     * @param backwards whether the items are those that are linked to
     */
    static String links(Collection<String> items, List<String> properties, boolean backwards, int most)
    {
        var known = properties.isEmpty() ? "FILTER(STRSTARTS(STR(?link), \"" + PROPERTY + "P\"))" : "VALUES ?link { " + properties.stream().map(id -> "wdt:" + id).collect(Collectors.joining(" ")) + " }";
        return "SELECT ?from ?link ?to WHERE {\n  VALUES %s { %s }\n  ?from ?link ?to .\n  %s\n  FILTER(STRSTARTS(STR(%s), \"%sQ\"))\n} LIMIT %d".formatted(backwards ? "?to" : "?from", entities(items), known, backwards ? "?from" : "?to", ENTITY, most);
    }

    private static String entities(Collection<String> ids)
    {
        return ids.stream().map(id -> "wd:" + requireEntity(id)).collect(Collectors.joining(" "));
    }

    private static String path(String property)
    {
        return ID.matcher(property).replaceAll("wdt:$0");
    }

    private static String valueOf(String written)
    {
        return ITEM.matcher(written).matches() ? "wd:" + written : quoted(written);
    }

    private static String quoted(String text)
    {
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + '"';
    }
}
