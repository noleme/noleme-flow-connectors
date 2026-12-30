package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Hexagons;
import com.noleme.flow.playground.module.chart.Chart.Rows;
import com.noleme.flow.playground.module.chart.Chart.Scale;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.Optional;
import java.util.stream.Stream;

/**
 * Shows where most rows are on a map, or the average of a number around each place.
 */
public record ChartDrawMapDensity(
    @JsonPropertyDescription("A numeric column: each hexagon then shows its average, instead of how many rows there are") Optional<String> value,
    @JsonPropertyDescription(ChartSettings.LATITUDE) Optional<String> latitude,
    @JsonPropertyDescription(ChartSettings.LONGITUDE) Optional<String> longitude,
    @JsonPropertyDescription(ChartSettings.SCALE) @JsonProperty(defaultValue = "LINEAR") Scale scale,
    @JsonPropertyDescription("The base color of the shades") @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title
) implements Transformer<DataFrame, Chart> {
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var north = kinds.latitude(this.latitude);
        var east = kinds.longitude(this.longitude);
        var about = new About(this.title, Optional.empty(), Optional.empty(), Optional.empty());
        var numbers = Stream.concat(Stream.of(north, east), this.value.stream()).toList();
        var all = Columns.of(about, Stream.empty()).numbers(numbers).required(numbers).rows(table, Integer.MAX_VALUE).shown();
        var cells = Honeycomb.over(all, north, east, this.value);
        var color = this.value.map(Honeycomb::averageOf).orElse(Honeycomb.ROWS);
        return new Hexagons(about, color, cells.width(), this.scale, this.shades, new Rows(cells.cells(), table.height()).on(this.scale, color));
    }
}
