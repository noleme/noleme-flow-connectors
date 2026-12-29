package com.noleme.flow.playground.module.chart;

import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Rows;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** What bars and lines are of, with the columns that the flow leaves out. */
record Series(String x, List<String> y, Optional<String> color)
{
    static Series of(Kinds kinds, Optional<String> x, Optional<List<String>> y, Optional<String> color)
    {
        var named = Stream.concat(y.stream().flatMap(List::stream), color.stream()).toList();
        var along = x.orElseGet(() -> kinds.first("x", Stream.concat(kinds.along().stream(), kinds.columns().keySet().stream()).toList(), named.stream()));
        /* A flow that names both has its rows drawn one by one, even with the same x */
        boolean isAsNamed = x.isPresent() && y.isPresent() || y.stream().anyMatch(columns -> columns.size() > 1);
        var each = color.or(() -> isAsNamed || !kinds.isRepeated(along) ? Optional.empty() : kinds.names().stream().filter(name -> !name.equals(along)).findFirst());
        return new Series(along, y.orElseGet(() -> numbersOf(kinds, Stream.concat(Stream.of(along), each.stream()), each.isPresent() ? 1 : ChartProperties.DEFAULT.columns())), each);
    }

    Columns columns(About about)
    {
        return Columns.of(about, Stream.concat(Stream.of(this.x), this.color.stream())).numbers(this.y).required(Stream.concat(Stream.of(this.x), this.color.stream()).toList());
    }

    boolean isFarApart(Rows rows)
    {
        var highest = this.y.stream()
            .mapToDouble(name -> rows.shown().stream().filter(row -> row.containsKey(name)).mapToDouble(row -> Math.abs(((Number) row.get(name)).doubleValue())).max().orElse(0))
            .filter(one -> one > 0)
            .summaryStatistics()
        ;
        return highest.getCount() > 1 && highest.getMax() >= ChartProperties.DEFAULT.farApart() * highest.getMin();
    }

    static List<String> numbersOf(Kinds kinds, Stream<String> taken, int most)
    {
        var others = taken.toList();
        var numbers = kinds.numbers().stream().filter(name -> !others.contains(name)).limit(most).toList();
        if (numbers.isEmpty() && kinds.hasRows())
            throw kinds.missing("y");
        return numbers;
    }

    static void requireColumns(Optional<List<String>> y)
    {
        if (y.isPresent() && (y.get().isEmpty() || y.get().size() > ChartProperties.DEFAULT.columns()))
            throw new IllegalArgumentException("y has 1 to " + ChartProperties.DEFAULT.columns() + " columns");
    }

    static void requireSeries(Optional<List<String>> y, Optional<String> color, Optional<Boolean> apart, boolean stacked)
    {
        requireColumns(y);
        if (color.isPresent() && y.isPresent() && y.get().size() > 1)
            throw new IllegalArgumentException("color is for a table with its numbers in one column, but y has " + y.get().size());
        if (stacked && apart.orElse(false))
            throw new IllegalArgumentException("apart can't be used with stacked or share");
    }
}
