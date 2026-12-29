package com.noleme.flow.playground.module.chart;

import org.dflib.DataFrame;
import tools.jackson.databind.JsonNode;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the columns of a table hold, to find those that a flow doesn't name. Their values tell it, as a file has its numbers and its
 * dates as texts. So do a few names, of numbers that aren't there to be measured.
 *
 * @param columns in the order of the table. Without any row, they are all {@code OTHER}
 */
record Kinds(SequencedMap<String, Column> columns, boolean hasRows)
{
    /** @param isRepeated whether several rows have the same value */
    record Column(Kind kind, boolean isRepeated) {}

    /** {@code OTHER} is an id, what has fields of its own, or nothing at all: it's only drawn if a flow names it. */
    enum Kind { DATE, NAME, NUMBER, OTHER }

    /* What the page reads as a date */
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}(-\\d{2}([T ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(Z|[+-]\\d{2}:?\\d{2})?)?)?");
    /* 01 or 007 is a code */
    private static final Pattern NUMBER = Pattern.compile("[+-]?((0|[1-9]\\d*)(\\.\\d+)?|\\.\\d+)([eE][+-]?\\d+)?");
    private static final Pattern PART_OF_A_DATE = Pattern.compile("(?i)year|quarter|month|week|weekday|day|hour");
    private static final Pattern ID = Pattern.compile("(?i:id|.*_id)|.*[a-z]Id");

    static Kinds of(DataFrame table)
    {
        var first = table.head(ChartProperties.DEFAULT.rows());
        var columns = new LinkedHashMap<String, Column>();
        for (var name : first.getColumnsIndex())
            columns.put(name, columnOf(name, first.getColumn(name)));
        return new Kinds(columns, table.height() > 0);
    }

    private static Column columnOf(String name, Iterable<?> values)
    {
        boolean areDates = true;
        boolean areNumbers = true;
        boolean isRepeated = false;
        var texts = new HashSet<String>();
        for (Object value : values)
        {
            if (value instanceof JsonNode node && node.isContainer() || value instanceof Map || value instanceof Collection)
                return new Column(Kind.OTHER, false);
            var text = value == null ? "" : value.toString().strip();
            if (text.isEmpty())
                continue;
            isRepeated |= !texts.add(text);
            areDates = areDates && DATE.matcher(text).matches();
            areNumbers = areNumbers && (value instanceof Number || NUMBER.matcher(text).matches());
        }
        if (texts.isEmpty() || ID.matcher(name).matches())
            return new Column(Kind.OTHER, isRepeated);
        if (areDates || areNumbers && PART_OF_A_DATE.matcher(name).matches())
            return new Column(Kind.DATE, isRepeated);
        return new Column(areNumbers ? Kind.NUMBER : Kind.NAME, isRepeated);
    }

    /** What numbers can be about: the dates first, then the names. */
    List<String> along()
    {
        return Stream.concat(this.all(Kind.DATE), this.all(Kind.NAME)).toList();
    }

    List<String> names()
    {
        return this.all(Kind.NAME).toList();
    }

    List<String> numbers()
    {
        return this.all(Kind.NUMBER).toList();
    }

    boolean isNumber(String name)
    {
        return this.columns.containsKey(name) && this.columns.get(name).kind() == Kind.NUMBER;
    }

    /** @param pattern whatever its case */
    List<String> named(String pattern)
    {
        return this.columns.keySet().stream().filter(name -> name.matches("(?i:" + pattern + ")")).toList();
    }

    /**
     * The first one that isn't taken. Without any row there is nothing to draw, whichever it is: it's empty.
     *
     * @param setting the one that the flow leaves out
     * @throws IllegalArgumentException if there is none
     */
    String first(String setting, List<String> among, Stream<String> taken)
    {
        var others = taken.toList();
        return among.stream().filter(name -> !others.contains(name)).findFirst().or(() -> this.hasRows ? Optional.empty() : Optional.of(""))
            .orElseThrow(() -> this.missing(setting))
        ;
    }

    /** Where things are: the column that a flow names, or the one that is called so. */
    String latitude(Optional<String> named)
    {
        return named.orElseGet(() -> this.first("latitude", this.named("lat|latitude"), Stream.empty()));
    }

    String longitude(Optional<String> named)
    {
        return named.orElseGet(() -> this.first("longitude", this.named("lon|lng|long|longitude"), Stream.empty()));
    }

    IllegalArgumentException missing(String setting)
    {
        return new IllegalArgumentException("no column of the table fits " + setting + ": name one. It has " + this.told());
    }

    boolean isRepeated(String name)
    {
        return this.columns.containsKey(name) && this.columns.get(name).isRepeated();
    }

    private Stream<String> all(Kind kind)
    {
        return this.columns.entrySet().stream().filter(column -> column.getValue().kind() == kind).map(Map.Entry::getKey);
    }

    /** As in {@code day (dates), shop (texts), sales (numbers)}. */
    private String told()
    {
        return this.columns.entrySet().stream()
            .map(column -> column.getKey() + switch (column.getValue().kind()) {
                case DATE -> " (dates)";
                case NAME -> " (texts)";
                case NUMBER -> " (numbers)";
                case OTHER -> "";
            })
            .collect(Collectors.joining(", "))
        ;
    }
}
