package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Bars;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Level;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;

/**
 * Draws a bar for each row, side by side or stacked. Bars are horizontal for names, and vertical for dates and numbers.
 */
public record ChartDrawBars(
    @JsonPropertyDescription(ChartSettings.X) Optional<String> x,
    @JsonPropertyDescription(ChartSettings.SEVERAL) Optional<List<String>> y,
    @JsonPropertyDescription(ChartSettings.EACH) Optional<String> color,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.UNIT) Optional<String> unit,
    @JsonPropertyDescription("Stacks the bars instead of placing them side by side") @JsonProperty(defaultValue = "false") boolean stacked,
    @JsonPropertyDescription("Shows percentages instead of values: the share of each part in its bar, or of each bar in the total") @JsonProperty(defaultValue = "false") boolean share,
    @JsonPropertyDescription(ChartSettings.APART) Optional<Boolean> apart,
    @JsonPropertyDescription(ChartSettings.LEVELS) Optional<List<Level>> levels,
    @JsonPropertyDescription(ChartSettings.BASE) @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart>
{
    public ChartDrawBars
    {
        Series.requireSeries(y, color, apart, stacked || share);
    }

    @Override
    public Chart transform(DataFrame table)
    {
        var series = Series.of(Kinds.of(table), this.x, this.y, this.color);
        var about = new About(this.title, this.tooltip, this.tooltipImages, this.unit);
        var rows = series.columns(about).most(series.x(), ChartProperties.DEFAULT.bars()).rows(table, series.color().isPresent() ? ChartProperties.DEFAULT.rows() : ChartProperties.DEFAULT.bars());
        boolean areApart = this.apart.orElseGet(() -> this.y.isEmpty() && this.levels.isEmpty() && !this.stacked && !this.share && series.isFarApart(rows));
        return new Bars(about, series.x(), series.y(), series.color(), this.stacked || this.share, this.share, areApart, this.levels.orElse(List.of()), this.shades, rows);
    }
}
