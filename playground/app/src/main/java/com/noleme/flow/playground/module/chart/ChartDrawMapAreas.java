package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.playground.module.chart.Chart.About;
import com.noleme.flow.playground.module.chart.Chart.Areas;
import com.noleme.flow.playground.module.chart.Chart.Borders;
import com.noleme.flow.playground.module.chart.Chart.Images;
import com.noleme.flow.playground.module.chart.Chart.Scale;
import com.noleme.flow.playground.module.chart.Chart.Shades;
import org.dflib.DataFrame;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Shades the areas of a map by a number.
 */
public record ChartDrawMapAreas(
    @JsonPropertyDescription("The areas to show") @JsonProperty(defaultValue = "COUNTRIES") Borders borders,
    @JsonPropertyDescription("The column that tells which area a row is about. For countries: a code of two or three letters, or the English name. For French departments: the number, such as `35` or `2A`, or the name. By default, the column with the most of them") Optional<String> area,
    @JsonPropertyDescription("The column to color by. By default, the first numeric column. Numbers are shown as shades. For other values, the three most frequent ones get a color and the rest are grouped") Optional<String> color,
    @JsonPropertyDescription(ChartSettings.SCALE) @JsonProperty(defaultValue = "LINEAR") Scale scale,
    @JsonPropertyDescription("The base color of the shades") @JsonProperty(defaultValue = "BLUE") Shades shades,
    @JsonPropertyDescription(ChartSettings.TITLE) Optional<String> title,
    @JsonPropertyDescription(ChartSettings.TOOLTIP) Optional<String> tooltip,
    @JsonPropertyDescription(ChartSettings.TOOLTIP_IMAGES) Optional<Images> tooltipImages
) implements Transformer<DataFrame, Chart>
{
    @Override
    public Chart transform(DataFrame table)
    {
        var kinds = Kinds.of(table);
        var where = this.area.orElseGet(() -> this.areaOf(table, kinds));
        var shown = this.color.orElseGet(() -> kinds.first("color", kinds.numbers(), Stream.of(where)));
        var about = new About(this.title, this.tooltip, this.tooltipImages, Optional.empty());
        var columns = Columns.of(about, Stream.of(where, shown)).numbers(Stream.of(shown).filter(kinds::isNumber).toList()).required(List.of(where, shown));
        var rows = columns.rows(table, ChartProperties.DEFAULT.rows());

        var codes = new LinkedHashMap<String, String>();
        var unknown = new LinkedHashSet<String>();
        for (var row : rows.shown())
        {
            var value = BorderAreas.textOf(row.get(where));
            BorderAreas.find(this.borders, row.get(where)).ifPresentOrElse(area -> {
                if (codes.containsKey(value) || codes.containsValue(area.code()))
                    throw new IllegalArgumentException("the column " + where + " has " + area.name() + " several times, but it only has one shade: group the rows first, with dflib.query");
                codes.put(value, area.code());
            }, () -> unknown.add(value));
        }
        if (codes.isEmpty() && !unknown.isEmpty())
            throw new IllegalArgumentException("the column " + where + " has no " + BorderAreas.nameOf(this.borders) + ". It has " + String.join(", ", some(unknown)));
        var known = rows.only(row -> codes.containsKey(BorderAreas.textOf(row.get(where))));
        return new Areas(about, this.borders, where, codes, some(unknown), shown, this.scale, this.shades, known.on(this.scale, shown));
    }

    /** The one with the most areas, each of them once. A small number may be that of a department too: texts come first. */
    private String areaOf(DataFrame table, Kinds kinds)
    {
        var first = table.head(ChartProperties.DEFAULT.rows());
        for (var names : List.of(kinds.names(), kinds.numbers()))
        {
            var howMany = new LinkedHashMap<String, Integer>();
            for (var name : names)
            {
                var values = new ArrayList<Object>();
                first.getColumn(name).forEach(values::add);
                var areas = values.stream().filter(Objects::nonNull).flatMap(value -> BorderAreas.find(this.borders, value).stream()).toList();
                int apart = Set.copyOf(areas).size();
                howMany.put(name, apart - (areas.size() - apart));
            }
            var most = howMany.entrySet().stream().filter(one -> one.getValue() > 0).max(Map.Entry.comparingByValue());
            if (most.isPresent())
                return most.get().getKey();
        }
        return kinds.first("area", List.of(), Stream.empty());
    }

    private static List<String> some(LinkedHashSet<String> values)
    {
        return values.stream().limit(5).toList();
    }
}
