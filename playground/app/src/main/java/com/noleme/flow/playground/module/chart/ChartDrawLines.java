package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Level;
import com.noleme.flow.playground.module.chart.Chart.Lines;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;

/**
 * Draws a line for each numeric column, or stacked areas, such as a rate day after day.
 */
public record ChartDrawLines(
    @JsonPropertyDescription(ChartSettings.X) Optional<String> x,
    @JsonPropertyDescription(ChartSettings.SEVERAL) Optional<List<String>> y,
    @JsonPropertyDescription(ChartSettings.EACH) Optional<String> color,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.UNIT) Optional<String> unit,
    @JsonPropertyDescription("Draws stacked areas instead of lines, to show the total") @JsonProperty(defaultValue = "false") boolean stacked,
    @JsonPropertyDescription(ChartSettings.APART) Optional<Boolean> apart,
    @JsonPropertyDescription(ChartSettings.LEVELS) Optional<List<Level>> levels,
    @JsonPropertyDescription(ChartSettings.BASE) @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart> {
    public ChartDrawLines
    {
        Series.requireSeries(y, color, apart, stacked);
    }

    @Override
    public Chart transform(DataFrame table)
    {
        var series = Series.of(Kinds.of(table), this.x, this.y, this.color);
        var about = new About(this.title, this.tooltip, this.tooltipImages, this.unit);
        var rows = series.columns(about).rows(table, ChartProperties.DEFAULT.rows());
        boolean areApart = this.apart.orElseGet(() -> this.y.isEmpty() && this.levels.isEmpty() && !this.stacked && series.isFarApart(rows));
        return new Lines(about, series.x(), series.y(), series.color(), this.stacked, areApart, this.levels.orElse(List.of()), this.shades, rows);
    }
}
