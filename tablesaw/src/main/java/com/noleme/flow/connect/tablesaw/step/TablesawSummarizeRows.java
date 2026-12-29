package com.noleme.flow.connect.tablesaw.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import tech.tablesaw.aggregate.AggregateFunction;
import tech.tablesaw.aggregate.AggregateFunctions;
import tech.tablesaw.api.Table;

import java.util.List;

/**
 * Groups rows and computes totals, such as the amount by customer.
 */
public record TablesawSummarizeRows(
    @JsonPropertyDescription("The columns to group by. If empty, the result is a single row") List<String> by,
    @JsonPropertyDescription("The columns to add up") List<String> of,
    List<Function> functions
) implements Transformer<Table, Table>
{
    public enum Function
    {
        SUM(AggregateFunctions.sum), MEAN(AggregateFunctions.mean), MEDIAN(AggregateFunctions.median), MIN(AggregateFunctions.min), MAX(AggregateFunctions.max), COUNT(AggregateFunctions.countNonMissing);

        private final AggregateFunction<?, ?> function;

        Function(AggregateFunction<?, ?> function)
        {
            this.function = function;
        }
    }

    public TablesawSummarizeRows
    {
        by = List.copyOf(by);
        of = List.copyOf(of);
        functions = List.copyOf(functions);
    }

    @Override
    public Table transform(Table table)
    {
        var summary = table.summarize(this.of, this.functions.stream().map(function -> function.function).toArray(AggregateFunction<?, ?>[]::new));
        return this.by.isEmpty() ? summary.apply() : summary.by(this.by.toArray(String[]::new));
    }
}
