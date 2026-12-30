package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.settings.InputsOf;
import com.noleme.flow.connect.module.settings.Limits;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Filters, computes, groups, sorts and limits a table. What is set is done in this order.
 */
public record DflibQueryTable(
    @JsonPropertyDescription("1. Filter: the rows to keep, as in `long(amount) > 1000`" + Expressions.TYPED) Optional<String> where,
    @JsonPropertyDescription("2. Compute: the columns to keep or create, as in `customer, long(amount) / 100 as euros`") Optional<String> columns,
    @JsonPropertyDescription("3. Group: the columns to group by. Each group becomes one row, with the columns set in `values`") Optional<List<String>> by,
    @JsonPropertyDescription("The columns of each group, as in `customer, count() as orders`. If `by` is empty, the result is a single row" + Expressions.NOTHING) Optional<String> values,
    @JsonPropertyDescription("4. Sort: the sort order, as in `long(orders) desc, customer`") Optional<String> sort,
    @JsonPropertyDescription("5. Limit: how many rows to keep from the top") @Limits(min = 1) Optional<Integer> first,
    @InputsOf({"where", "columns", "values", "sort"}) Map<String, Object> inputs
) implements Transformer<DataFrame, DataFrame> {
    public DflibQueryTable(Optional<String> where, Optional<String> columns, Optional<List<String>> by, Optional<String> values, Optional<String> sort, Optional<Integer> first)
    {
        this(where, columns, by, values, sort, first, Map.of());
    }

    public DflibQueryTable
    {
        where = where.map(text -> named("where", () -> Expressions.filled(text, inputs)));
        columns = columns.map(text -> named("columns", () -> Expressions.filled(text, inputs)));
        values = values.map(text -> named("values", () -> Expressions.filled(text, inputs)));
        sort = sort.map(text -> named("sort", () -> Expressions.filled(text, inputs)));
        by = by.map(List::copyOf);
        if (Stream.of(where, columns, by, values, sort, first).allMatch(Optional::isEmpty))
            throw new IllegalArgumentException("there is nothing to do: set at least one of where, columns, by with values, sort and first");
        if (by.isPresent() && values.isEmpty())
            throw new IllegalArgumentException("by needs values, for the columns of its rows");
        where.ifPresent(text -> named("where", () -> new DflibFilterRows(text)));
        columns.ifPresent(text -> named("columns", () -> new DflibSelectColumns(text)));
        values.ifPresent(text -> named("values", () -> new DflibGroupRows(List.of(), text)));
        sort.ifPresent(text -> named("sort", () -> new DflibSortRows(text)));
    }

    @Override
    public DataFrame transform(DataFrame table)
    {
        var kept = this.where.map(condition -> table.rows(condition).select()).orElse(table);
        var made = this.columns.map(columns -> kept.cols().select(columns)).orElse(kept);
        var grouped = this.values.map(values -> DflibGroupRows.grouped(made, this.by.orElse(List.of()), values)).orElse(made);
        var sorted = this.sort.map(sorters -> grouped.sort(sorters)).orElse(grouped);
        return this.first.map(sorted::head).orElse(sorted).materialize();
    }

    /** There are several texts here: a problem tells which one it is in. */
    private static <T> T named(String setting, Supplier<T> check)
    {
        try {
            return check.get();
        }
        catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(setting + " " + e.getMessage(), e);
        }
    }
}
