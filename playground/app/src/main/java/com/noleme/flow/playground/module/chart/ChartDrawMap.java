package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Places;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Puts each row on a map, with a pictogram and a name.
 */
public record ChartDrawMap(
    @JsonPropertyDescription(ChartSettings.LATITUDE) Optional<String> latitude,
    @JsonPropertyDescription(ChartSettings.LONGITUDE) Optional<String> longitude,
    @JsonPropertyDescription("The label next to each place, with columns in braces, as in `{town} {temperature} °C`. Overlapping labels appear when you zoom in, and the first rows have priority") Optional<String> name,
    @JsonPropertyDescription("A pictogram such as `pin`, `home` or `bolt`, or an emoji. You can also take it from a column, as in `{kind}`") @JsonProperty(defaultValue = "pin") String pictogram,
    @JsonPropertyDescription(ChartSettings.COLOR) Optional<String> color,
    @JsonPropertyDescription(ChartSettings.SHADES) @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart> {
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var north = kinds.latitude(this.latitude);
        var east = kinds.longitude(this.longitude);
        var about = new About(this.title, this.tooltip, this.tooltipImages, Optional.empty());
        var position = List.of(north, east);
        var numbers = Stream.concat(position.stream(), this.color.stream().filter(kinds::isNumber)).toList();
        var columns = Columns.of(about, Stream.of(this.name.stream().flatMap(Columns::namedIn), this.color.stream(), Columns.namedIn(this.pictogram)).flatMap(names -> names));
        return new Places(about, north, east, this.name, this.pictogram, this.color, this.shades, columns.numbers(numbers).required(position).rows(table, ChartProperties.DEFAULT.rows()));
    }
}
