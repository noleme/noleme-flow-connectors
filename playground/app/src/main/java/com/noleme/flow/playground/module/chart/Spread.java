package com.noleme.flow.playground.module.chart;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * How numbers are spread. It's computed here, as all the rows of a table count, and the page only has some.
 */
final class Spread
{
    private Spread() {}

    /**
     * How many numbers are in each range, from the lowest one: {@code from}, which is in it, {@code to}, which isn't, and {@code rows}. One
     * without any number isn't there.
     *
     * @param step how wide they are. A round number without it
     */
    static List<Map<String, Object>> ranges(List<Number> numbers, Optional<BigDecimal> step)
    {
        if (numbers.isEmpty())
            return List.of();
        var values = numbers.stream().map(number -> new BigDecimal(number.toString())).toList();
        var width = step.orElseGet(() -> widthFor(values));
        var counts = values.stream().collect(Collectors.groupingBy(value -> value.divide(width, 0, RoundingMode.FLOOR), TreeMap::new, Collectors.counting()));
        int most = ChartProperties.DEFAULT.ranges();
        if (counts.size() > most)
            throw new IllegalArgumentException("a step of " + width.toPlainString() + " makes " + counts.size() + " ranges, but a chart has " + most + " at most");
        return counts.entrySet().stream().map(range -> range(range.getKey(), width, range.getValue())).toList();
    }

    private static Map<String, Object> range(BigDecimal index, BigDecimal width, long rows)
    {
        var range = new LinkedHashMap<String, Object>();
        range.put("from", index.multiply(width));
        range.put("to", index.add(BigDecimal.ONE).multiply(width));
        range.put("rows", rows);
        return range;
    }

    /** 1, 2 or 5, or ten times that and so on, for more ranges when there are more numbers. */
    private static BigDecimal widthFor(List<BigDecimal> values)
    {
        var extent = values.stream().max(BigDecimal::compareTo).orElseThrow().subtract(values.stream().min(BigDecimal::compareTo).orElseThrow());
        if (extent.signum() == 0)
            return BigDecimal.ONE;
        var least = extent.divide(BigDecimal.valueOf(Math.clamp(Math.round(2 * Math.cbrt(values.size())), 5, 30)), MathContext.DECIMAL32);
        var unit = BigDecimal.ONE.scaleByPowerOfTen(least.precision() - least.scale() - 1);
        var width = Stream.of(1, 2, 5, 10).map(times -> unit.multiply(BigDecimal.valueOf(times))).filter(one -> one.compareTo(least) >= 0).findFirst().orElseThrow();
        boolean areWhole = values.stream().allMatch(value -> value.stripTrailingZeros().scale() <= 0);
        return areWhole ? width.max(BigDecimal.ONE) : width;
    }

    /** For each name, in the order of the table: how many rows it has, the lowest and the highest number, and those that a quarter, a half and three quarters are under. */
    static List<Map<String, Object>> boxes(List<Map<String, Object>> rows, String x, String by)
    {
        var numbers = rows.stream().collect(Collectors.groupingBy(row -> row.get(by), LinkedHashMap::new, Collectors.mapping(row -> ((Number) row.get(x)).doubleValue(), Collectors.toList())));
        return numbers.entrySet().stream().map(one -> box(one.getKey(), one.getValue().stream().mapToDouble(value -> value).sorted().toArray())).toList();
    }

    private static Map<String, Object> box(Object name, double[] sorted)
    {
        var box = new LinkedHashMap<String, Object>();
        box.put("name", name);
        box.put("rows", sorted.length);
        box.put("lowest", sorted[0]);
        box.put("quarter", at(sorted, 0.25));
        box.put("median", at(sorted, 0.5));
        box.put("three quarters", at(sorted, 0.75));
        box.put("highest", sorted[sorted.length - 1]);
        return box;
    }

    /** Between the two that are the nearest, as a spreadsheet does. */
    private static double at(double[] sorted, double part)
    {
        double place = (sorted.length - 1) * part;
        double low = sorted[(int) Math.floor(place)];
        double high = sorted[(int) Math.ceil(place)];
        return low + (high - low) * (place - Math.floor(place));
    }
}
