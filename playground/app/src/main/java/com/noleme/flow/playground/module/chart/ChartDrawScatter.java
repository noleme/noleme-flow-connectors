package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Points;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Draws a dot for each row, to see how two numbers relate.
 */
public record ChartDrawScatter(
    @JsonPropertyDescription("The numeric column for the horizontal axis. By default, the first one") Optional<String> x,
    @JsonPropertyDescription("The numeric column for the vertical axis. By default, the next one") Optional<String> y,
    @JsonPropertyDescription(ChartSettings.COLOR) Optional<String> color,
    @JsonPropertyDescription(ChartSettings.SHADES) @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription("The numeric column that sets the size of each dot") Optional<String> size,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart> {
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var along = this.x.orElseGet(() -> kinds.first("x", kinds.numbers(), this.y.stream()));
        var up = this.y.orElseGet(() -> kinds.first("y", kinds.numbers(), Stream.of(along)));
        var about = new About(this.title, this.tooltip, this.tooltipImages, Optional.empty());
        var numbers = Stream.of(Stream.of(along, up), this.size.stream(), this.color.stream().filter(kinds::isNumber)).flatMap(names -> names).toList();
        return new Points(about, along, up, this.color, this.shades, this.size, Columns.of(about, this.color.stream()).numbers(numbers).required(List.of(along, up)).rows(table, ChartProperties.DEFAULT.rows()));
    }
}
