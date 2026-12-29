package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Paths;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Draws the way that something went on a map, from row to row.
 */
public record ChartDrawMapPath(
    @JsonPropertyDescription(ChartSettings.LATITUDE) Optional<String> latitude,
    @JsonPropertyDescription(ChartSettings.LONGITUDE) Optional<String> longitude,
    @JsonPropertyDescription("Draws a line for each value of this column, such as the bus that a row is about. The three with the most rows get a color and the rest are grouped. By default, all rows are one line") Optional<String> color,
    @JsonPropertyDescription(ChartSettings.BASE) @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart>
{
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var position = List.of(kinds.latitude(this.latitude), kinds.longitude(this.longitude));
        var about = new About(this.title, this.tooltip, this.tooltipImages, Optional.empty());
        var columns = Columns.of(about, this.color.stream()).numbers(position).required(Stream.concat(position.stream(), this.color.stream()).toList());
        return new Paths(about, position.getFirst(), position.getLast(), this.color, this.shades, columns.rows(table, ChartProperties.DEFAULT.rows()));
    }
}
