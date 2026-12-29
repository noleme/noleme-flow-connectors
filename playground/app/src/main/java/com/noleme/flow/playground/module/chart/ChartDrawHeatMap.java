package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Cells;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Shades a cell where two columns meet, such as the orders by day and hour.
 */
public record ChartDrawHeatMap(
    @JsonPropertyDescription("The column for the horizontal axis, such as the hour. By default, the first column with dates, or else with text") Optional<String> x,
    @JsonPropertyDescription("The column for the vertical axis, such as the day of the week. By default, the next column") Optional<String> y,
    @JsonPropertyDescription("The column with the numbers to shade by. By default, the last numeric column") Optional<String> color,
    @JsonPropertyDescription("The base color of the shades") @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.UNIT) Optional<String> unit,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart>
{
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var shade = this.color.orElseGet(() -> kinds.first("color", kinds.numbers().reversed(), Stream.concat(this.x.stream(), this.y.stream())));
        /* Two numbers can go along and down too, as in a grid */
        var others = Stream.concat(kinds.along().stream(), kinds.numbers().stream()).toList();
        var along = this.x.orElseGet(() -> kinds.first("x", others, Stream.concat(this.y.stream(), Stream.of(shade))));
        var down = this.y.orElseGet(() -> kinds.first("y", others, Stream.of(along, shade)));
        var about = new About(this.title, this.tooltip, this.tooltipImages, this.unit);
        var columns = Columns.of(about, Stream.of(along, down)).numbers(List.of(shade)).required(List.of(along, down, shade)).most(along, ChartProperties.DEFAULT.cellsAlong()).most(down, ChartProperties.DEFAULT.bars());
        return new Cells(about, along, down, shade, this.shades, columns.rows(table, ChartProperties.DEFAULT.rows()));
    }
}
