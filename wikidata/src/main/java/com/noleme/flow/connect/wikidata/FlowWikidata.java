package com.noleme.flow.connect.wikidata;

import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.wikidata.Sparql.Order;
import com.noleme.flow.connect.wikidata.Term.Entity;
import com.noleme.flow.connect.wikidata.Wikidata.Among;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What Wikidata knows, as rows. The {@link Wikidata} is given: it can be shared by any number of flows, and whoever opened it closes it.
 */
public final class FlowWikidata
{
    private static final Pattern SORT = Pattern.compile("(.+?)(?:\\s+(asc|desc))?", Pattern.CASE_INSENSITIVE);

    private FlowWikidata() {}

    /**
     * Finds items or properties from a name, the best matches first. Each has an {@code id}, a {@code name} and a {@code description}.
     *
     * @param first how many at most
     */
    public static Transformer<String, List<Map<String, Object>>> search(Wikidata wikidata, Among among, int first)
    {
        return name -> wikidata.search(name, among, first);
    }

    /**
     * Finds the items that match, each with its {@code id}, {@code name}, {@code description} and the columns.
     *
     * @param sort one of the columns, such as {@code population desc}. Items without a value for it are left out
     * @param first how many at most
     */
    public static Extractor<List<Map<String, Object>>> find(Wikidata wikidata, WikidataFilter filter, List<WikidataColumn> columns, Optional<String> sort, int first)
    {
        var all = WikidataColumn.distinct(columns);
        var order = orderOf(sort, all);
        return () -> {
            var sorted = new LinkedHashMap<String, Optional<Term>>();
            wikidata.ask(Sparql.find(filter, order.map(Sorted::order), first)).forEach(row -> {
                if (row.get("item") instanceof Entity(var id))
                    sorted.put(id, Optional.ofNullable(row.get("order")));
            });
            var items = wikidata.describe(sorted.keySet(), all);
            /* Of several values, such as two populations, the one that it is sorted by */
            order.map(Sorted::column).filter(column -> !column.all()).ifPresent(column -> items.forEach(item -> sorted.get(item.get("id").toString())
                .filter(term -> !(term instanceof Entity))
                .ifPresent(term -> item.put(column.name(), Terms.read(term, Map.of())))));
            return items;
        };
    }

    /**
     * Reads the properties of items from their ids, as {@link #find} gives them. One that is unknown only has its id.
     */
    public static <I extends Collection<String>> Transformer<I, List<Map<String, Object>>> read(Wikidata wikidata, List<WikidataColumn> columns)
    {
        var all = WikidataColumn.distinct(columns);
        return ids -> wikidata.describe(ids, all);
    }

    /**
     * Follows the links of items to others, then the links of those: the nearest ones first, and each one once. A link has {@code from},
     * {@code link} and {@code to}, which are ids, and the names of the three in {@code from_name}, {@code link_name} and {@code to_name}.
     */
    public static <I extends Collection<String>> Transformer<I, List<Map<String, Object>>> links(Wikidata wikidata, WikidataTrail trail)
    {
        return ids -> new Links(wikidata, trail).from(ids);
    }

    /**
     * Gives the rows of a query in SPARQL. An item is there by its id, and a row without a value for a variable doesn't have it.
     */
    public static Extractor<List<Map<String, Object>>> query(Wikidata wikidata, String sparql)
    {
        return () -> wikidata.ask(sparql).stream().map(terms -> {
            var row = new LinkedHashMap<String, Object>();
            terms.forEach((name, term) -> row.put(name, Terms.read(term, Map.of())));
            return (Map<String, Object>) row;
        }).toList();
    }

    private record Sorted(WikidataColumn column, Order order) {}

    private static Optional<Sorted> orderOf(Optional<String> sort, List<WikidataColumn> columns)
    {
        return sort.map(String::strip).filter(written -> !written.isEmpty()).map(written -> {
            var parts = SORT.matcher(written);
            var name = parts.matches() ? parts.group(1) : written;
            var column = columns.stream().filter(one -> one.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("sort is by " + name + ", and there is no such column in properties" + (columns.isEmpty() ? "" : ". They are " + columns.stream().map(WikidataColumn::name).collect(Collectors.joining(", ")))));
            return new Sorted(column, new Order(column.property(), "desc".equalsIgnoreCase(parts.group(2))));
        });
    }
}
