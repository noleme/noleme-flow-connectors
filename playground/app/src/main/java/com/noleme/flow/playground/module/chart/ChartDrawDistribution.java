package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Boxes;
import com.noleme.flow.playground.module.chart.Chart.Ranges;
import com.noleme.flow.playground.module.chart.Chart.Rows;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Shows how the values of a numeric column are spread: a histogram, or a box plot for each group.
 */
public record ChartDrawDistribution(
    @JsonPropertyDescription("The column with the numbers. By default, the first numeric column") Optional<String> x,
    @JsonPropertyDescription("Draws one box plot for each value of this column, instead of a single histogram") Optional<String> by,
    @JsonPropertyDescription("The width of each histogram bar, such as `0.5`. By default, a round number that fits the data") Optional<BigDecimal> step,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.UNIT) Optional<String> unit,
    @JsonPropertyDescription(ChartSettings.BASE) @JsonProperty(defaultValue = "BLUE") Shades shades
) implements Transformer<DataFrame, Chart> {
    public ChartDrawDistribution
    {
        if (step.isPresent() && step.get().signum() <= 0)
            throw new IllegalArgumentException("step is more than 0");
        if (step.isPresent() && by.isPresent())
            throw new IllegalArgumentException("step is for a histogram, and by makes boxes");
    }

    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var numbers = this.x.orElseGet(() -> kinds.first("x", kinds.numbers(), this.by.stream()));
        var about = new About(this.title, Optional.empty(), Optional.empty(), this.unit);
        var columns = Columns.of(about, this.by.stream()).numbers(List.of(numbers));
        if (this.by.isEmpty())
        {
            var all = columns.required(List.of(numbers)).rows(table, Integer.MAX_VALUE).shown().stream().map(row -> (Number) row.get(numbers)).toList();
            return new Ranges(about, numbers, this.shades, new Rows(Spread.ranges(all, this.step), table.height()));
        }
        var name = this.by.get();
        var all = columns.required(List.of(numbers, name)).most(name, ChartProperties.DEFAULT.bars()).rows(table, Integer.MAX_VALUE).shown();
        return new Boxes(about, numbers, name, this.shades, new Rows(Spread.boxes(all, numbers, name), table.height()));
    }
}
