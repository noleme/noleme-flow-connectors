package com.noleme.flow.playground.module.chart;

import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Rows;
import org.dflib.DataFrame;
import org.dflib.row.RowProxy;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a chart takes of a table: only what it names, since the rest would go to the page for nothing.
 *
 * @param all as they are named: a column, or a field of what it has, as in {@code centre.coordinates.1}
 * @param numbers those of them that are numbers
 * @param required a row without one of these can't be drawn
 * @param most how many different values some of them can have. A row with another one is left out
 */
record Columns(Set<String> all, Set<String> numbers, Set<String> required, Map<String, Integer> most)
{
    private static final Pattern NAMED = Pattern.compile("\\{([^{}]+)}");

    static Columns of(About about, Stream<String> names)
    {
        return new Columns(Stream.concat(names, about.tooltip().stream().flatMap(Columns::namedIn)).collect(Collectors.toCollection(LinkedHashSet::new)), Set.of(), Set.of(), Map.of());
    }

    /** Those of a text such as {@code **{name}**: {bikes} bikes}. */
    static Stream<String> namedIn(String text)
    {
        return NAMED.matcher(text).results().map(name -> name.group(1));
    }

    Columns numbers(List<String> names)
    {
        var all = new LinkedHashSet<>(this.all);
        all.addAll(names);
        return new Columns(all, Set.copyOf(names), this.required, this.most);
    }

    Columns required(List<String> names)
    {
        return new Columns(this.all, this.numbers, Set.copyOf(names), this.most);
    }

    Columns most(String name, int howMany)
    {
        var most = new LinkedHashMap<>(this.most);
        most.put(name, howMany);
        return new Columns(this.all, this.numbers, this.required, most);
    }

    /** The first ones that can be drawn. */
    Rows rows(DataFrame table, int most)
    {
        /* A list without any item makes a table without columns */
        if (table.height() > 0)
            this.all.forEach(name -> columnOf(table, name));
        var shown = new ArrayList<Map<String, Object>>();
        var seen = new HashMap<String, Set<Object>>();
        int number = 0;
        for (var row : table)
        {
            number++;
            if (shown.size() == most)
                break;
            var values = this.values(table, row, number);
            if (values.keySet().containsAll(this.required) && this.haveRoom(values, seen))
                shown.add(values);
        }
        return new Rows(shown, table.height());
    }

    private boolean haveRoom(Map<String, Object> values, Map<String, Set<Object>> seen)
    {
        return this.most.entrySet().stream().allMatch(limit -> {
            var former = seen.computeIfAbsent(limit.getKey(), _ -> new HashSet<>());
            var value = values.get(limit.getKey());
            return former.contains(value) || former.size() < limit.getValue() && former.add(value);
        });
    }

    /** Without those that are empty. */
    private Map<String, Object> values(DataFrame table, RowProxy row, int number)
    {
        var values = new LinkedHashMap<String, Object>();
        for (var name : this.all)
        {
            var column = columnOf(table, name);
            Optional<?> value = Optional.ofNullable(row.get(column));
            if (!column.equals(name))
                value = value.flatMap(_ -> Items.field(Map.of(column, row.get(column)), name));
            if (this.numbers.contains(name))
                value = value.flatMap(any -> number(any, table, name, number));
            value.ifPresent(any -> values.put(name, any));
        }
        return values;
    }

    /** The whole name first: a column may have a dot in its own. */
    private static String columnOf(DataFrame table, String name)
    {
        var columns = table.getColumnsIndex();
        if (columns.contains(name))
            return name;
        var first = name.split("\\.", 2)[0];
        if (columns.contains(first))
            return first;
        throw new IllegalArgumentException("the table has no column " + name + ". It has " + String.join(", ", columns));
    }

    /** A file has its numbers as texts. */
    private static Optional<Number> number(Object value, DataFrame table, String name, int row)
    {
        return switch (value) {
            case Double number when !Double.isFinite(number) -> Optional.empty();
            case Float number when !Float.isFinite(number) -> Optional.empty();
            case Number number -> Optional.of(number);
            case JsonNode node -> number(node.isNumber() ? node.numberValue() : node.asString(""), table, name, row);
            default -> {
                var text = value.toString().strip();
                if (text.isEmpty())
                    yield Optional.empty();
                try {
                    yield Optional.of(new BigDecimal(text));
                }
                catch (NumberFormatException _) {
                    var numbers = Kinds.of(table).numbers();
                    throw new IllegalArgumentException("the column " + name + " is drawn as a number, but row " + row + " has " + text + (numbers.isEmpty() ? "" : ". Those with numbers are " + String.join(", ", numbers)));
                }
            }
        };
    }
}
