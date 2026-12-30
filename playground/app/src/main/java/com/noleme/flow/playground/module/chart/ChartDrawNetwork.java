package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Layout;
import com.noleme.flow.playground.module.chart.Chart.Links;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Draws a line for each row, between the two things that it links.
 */
public record ChartDrawNetwork(
    @JsonPropertyDescription("The column with what each link starts from. By default, the one named `from` or `source`") Optional<String> from,
    @JsonPropertyDescription("The column with what each link leads to. By default, the one named `to` or `target`") Optional<String> to,
    @JsonPropertyDescription("The column with the name to show for `from`, when that one has ids. By default, the one named after it, such as `from_name`") Optional<String> fromName,
    @JsonPropertyDescription("The same, for `to`") Optional<String> toName,
    @JsonPropertyDescription("The column with the address of a picture of `from`, in `https`. By default, the one named after it, such as `from_image`. Without it, there are only dots") Optional<String> fromImage,
    @JsonPropertyDescription("The same, for `to`") Optional<String> toImage,
    @JsonPropertyDescription("The column that tells what each link is, such as `father`. The three most frequent values get a color. By default, the one named `link_name` or `link`") Optional<String> link,
    @JsonPropertyDescription("How the network is first drawn: `FREE` places linked things close to each other, `LEVELS` goes from left to right, and `CIRCLES` puts one of them in the middle. Anyone who looks at it can change it") @JsonProperty(defaultValue = "FREE") Layout layout,
    @JsonPropertyDescription("The base color") @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart> {
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var start = this.from.orElseGet(() -> kinds.first("from", kinds.named("from|source"), Stream.empty()));
        var end = this.to.orElseGet(() -> kinds.first("to", kinds.named("to|target"), Stream.empty()));
        var startName = this.fromName.or(() -> besides(start, "name", kinds));
        var endName = this.toName.or(() -> besides(end, "name", kinds));
        var startImage = this.fromImage.or(() -> besides(start, "image", kinds));
        var endImage = this.toImage.or(() -> besides(end, "image", kinds));
        var what = this.link.or(() -> Stream.of("link_?name", "link").flatMap(name -> kinds.named(name).stream()).findFirst());
        var about = new About(this.title, this.tooltip, this.tooltipImages, Optional.empty());
        var ends = List.of(start, end);
        var columns = Columns.of(about, Stream.of(ends.stream(), startName.stream(), endName.stream(), startImage.stream(), endImage.stream(), what.stream()).flatMap(names -> names)).required(ends);
        return new Links(about, start, end, startName, endName, startImage, endImage, what, this.layout, this.shades, columns.rows(table, ChartProperties.DEFAULT.links()));
    }

    /** What else is known of what a column has. */
    private static Optional<String> besides(String column, String what, Kinds kinds)
    {
        return kinds.named(Pattern.quote(column) + "_?" + what).stream().findFirst();
    }
}
