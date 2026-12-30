package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Figures;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Shows the numbers of the first row in large type, such as a total.
 */
public record ChartDrawNumbers(
    @JsonPropertyDescription("The columns with the numbers. By default, all numeric columns") Optional<List<String>> y,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.UNIT) Optional<String> unit
) implements Transformer<DataFrame, Chart> {
    public ChartDrawNumbers
    {
        Series.requireColumns(y);
    }

    @Override
    public Chart transform(DataFrame table)
    {
        var about = new About(this.title, Optional.empty(), Optional.empty(), this.unit);
        var numbers = this.y.orElseGet(() -> Series.numbersOf(Kinds.of(table), Stream.empty(), ChartProperties.DEFAULT.columns()));
        return new Figures(about, numbers, Columns.of(about, Stream.empty()).numbers(numbers).rows(table, 1));
    }
}
