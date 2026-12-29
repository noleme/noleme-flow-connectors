package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Bubbles;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Draws a circle for each row on a map, larger for a larger number.
 */
public record ChartDrawMapBubbles(
    @JsonPropertyDescription("The column with the number that the circles stand for. Rows without a number above 0 are left out. By default, the first numeric column that isn't a location") Optional<String> size,
    @JsonPropertyDescription(ChartSettings.LATITUDE) Optional<String> latitude,
    @JsonPropertyDescription(ChartSettings.LONGITUDE) Optional<String> longitude,
    @JsonPropertyDescription("The label next to each circle, with columns in braces, as in `{town}`. The largest circles have priority, and the others appear when you zoom in") Optional<String> name,
    @JsonPropertyDescription(ChartSettings.COLOR) Optional<String> color,
    @JsonPropertyDescription(ChartSettings.SHADES) @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart>
{
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var north = kinds.latitude(this.latitude);
        var east = kinds.longitude(this.longitude);
        var measured = this.size.orElseGet(() -> kinds.first("size", kinds.numbers(), Stream.of(north, east)));
        var about = new About(this.title, this.tooltip, this.tooltipImages, Optional.empty());
        var drawn = List.of(north, east, measured);
        var numbers = Stream.concat(drawn.stream(), this.color.stream().filter(kinds::isNumber)).toList();
        var columns = Columns.of(about, Stream.concat(this.name.stream().flatMap(Columns::namedIn), this.color.stream())).numbers(numbers).required(drawn);
        return new Bubbles(about, north, east, measured, this.name, this.color, this.shades, columns.rows(table, ChartProperties.DEFAULT.rows()).above0(measured));
    }
}
