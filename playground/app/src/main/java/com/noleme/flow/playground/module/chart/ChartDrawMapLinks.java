package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Routes;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Draws a line for each row on a map, between the two places that it links.
 */
public record ChartDrawMapLinks(
    @JsonPropertyDescription("The column with the latitude of the place where each link starts. By default, one named `from_lat` or similar") Optional<String> fromLatitude,
    @JsonPropertyDescription("The column with the longitude of the place where each link starts. By default, one named `from_lon` or similar") Optional<String> fromLongitude,
    @JsonPropertyDescription("The column with the latitude of the place where each link ends. By default, one named `to_lat` or similar") Optional<String> toLatitude,
    @JsonPropertyDescription("The column with the longitude of the place where each link ends. By default, one named `to_lon` or similar") Optional<String> toLongitude,
    @JsonPropertyDescription("The column with the number that the width of the lines stands for. Rows without a number above 0 are left out. By default, the first numeric column that isn't a location. Without any, all lines are the same") Optional<String> size,
    @JsonPropertyDescription(ChartSettings.COLOR) Optional<String> color,
    @JsonPropertyDescription(ChartSettings.SHADES) @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart>
{
    private static final String FROM = "(from|source|start|origin)";
    private static final String TO = "(to|target|end|destination)";
    private static final String LATITUDE = "_?(lat|latitude)";
    private static final String LONGITUDE = "_?(lon|lng|long|longitude)";

    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var startNorth = this.fromLatitude.orElseGet(() -> kinds.first("fromLatitude", kinds.named(FROM + LATITUDE), Stream.empty()));
        var startEast = this.fromLongitude.orElseGet(() -> kinds.first("fromLongitude", kinds.named(FROM + LONGITUDE), Stream.empty()));
        var endNorth = this.toLatitude.orElseGet(() -> kinds.first("toLatitude", kinds.named(TO + LATITUDE), Stream.empty()));
        var endEast = this.toLongitude.orElseGet(() -> kinds.first("toLongitude", kinds.named(TO + LONGITUDE), Stream.empty()));
        var ends = List.of(startNorth, startEast, endNorth, endEast);
        var measured = this.size.or(() -> kinds.numbers().stream().filter(name -> !ends.contains(name)).findFirst());
        var startName = kinds.named(FROM + "(_?name)?").stream().findFirst();
        var endName = kinds.named(TO + "(_?name)?").stream().findFirst();
        var about = new About(this.title, this.tooltip, this.tooltipImages, Optional.empty());
        var drawn = Stream.concat(ends.stream(), measured.stream()).toList();
        var numbers = Stream.concat(drawn.stream(), this.color.stream().filter(kinds::isNumber)).toList();
        var columns = Columns.of(about, Stream.of(startName, endName, this.color).flatMap(Optional::stream)).numbers(numbers).required(drawn);
        var rows = columns.rows(table, ChartProperties.DEFAULT.links());
        return new Routes(about, startNorth, startEast, endNorth, endEast, startName, endName, measured, this.color, this.shades, measured.map(rows::above0).orElse(rows));
    }
}
