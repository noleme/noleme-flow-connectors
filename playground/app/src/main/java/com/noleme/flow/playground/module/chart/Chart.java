package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.noleme.flow.playground.engine.activation.outcome.Drawing;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * What a page draws, with the rows that it needs. Each names columns, and a row has a value for each of those that are named. Those that
 * the flow left out have been found.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = Chart.Bars.class, name = "bars"),
    @JsonSubTypes.Type(value = Chart.Lines.class, name = "lines"),
    @JsonSubTypes.Type(value = Chart.Points.class, name = "points"),
    @JsonSubTypes.Type(value = Chart.Places.class, name = "places"),
    @JsonSubTypes.Type(value = Chart.Bubbles.class, name = "bubbles"),
    @JsonSubTypes.Type(value = Chart.Hexagons.class, name = "hexagons"),
    @JsonSubTypes.Type(value = Chart.Areas.class, name = "areas"),
    @JsonSubTypes.Type(value = Chart.Routes.class, name = "routes"),
    @JsonSubTypes.Type(value = Chart.Paths.class, name = "paths"),
    @JsonSubTypes.Type(value = Chart.Links.class, name = "links"),
    @JsonSubTypes.Type(value = Chart.Cells.class, name = "cells"),
    @JsonSubTypes.Type(value = Chart.Ranges.class, name = "ranges"),
    @JsonSubTypes.Type(value = Chart.Boxes.class, name = "boxes"),
    @JsonSubTypes.Type(value = Chart.Figures.class, name = "figures")
})
public sealed interface Chart extends Drawing
{
    About about();
    Rows rows();

    /**
     * @param tooltip in Markdown, with columns as in {@code {name}}
     * @param tooltipImages where its images go. Without it, none is loaded
     * @param unit of the numbers that are drawn
     */
    record About(Optional<String> title, Optional<String> tooltip, Optional<Images> tooltipImages, Optional<String> unit) {}

    /** On a line of their own, or on the left with the text around them. */
    enum Images { BLOCK, LEFT }

    /** @param total how many the table had: some may be left out */
    record Rows(List<Map<String, Object>> shown, int total)
    {
        Rows only(Predicate<Map<String, Object>> which)
        {
            return new Rows(this.shown.stream().filter(which).toList(), this.total);
        }

        /** What has a size: a circle or a line of nothing can't be seen. */
        Rows above0(String column)
        {
            return this.only(row -> ((Number) row.get(column)).doubleValue() > 0);
        }

        /** @throws IllegalArgumentException if the shades can't follow the numbers so */
        Rows on(Scale scale, String column)
        {
            if (scale == Scale.LOG && this.shown.stream().anyMatch(row -> row.get(column) instanceof Number number && number.doubleValue() < 0))
                throw new IllegalArgumentException("the scale LOG is for numbers from 0 up, but " + column + " has some under it");
            return this;
        }
    }

    /** What the page has shades of, for the numbers of a column. */
    enum Shades { BLUE, ORANGE, GREEN, PINK, VIOLET, RED }

    /** Where the things of a network go: those that are linked close to one another, from left to right, or around one of them. */
    enum Layout { FREE, LEVELS, CIRCLES }

    /** How the shades follow the numbers: in {@code LOG}, 10 is as far from 100 as 100 is from 1,000. */
    enum Scale { LINEAR, LOG }

    /** The areas that the page has the shapes of. */
    enum Borders { COUNTRIES, FRENCH_DEPARTMENTS }

    /** A line across a chart. */
    record Level(
        @JsonPropertyDescription("The value to draw the line at") double at,
        @JsonPropertyDescription("The label of the line, such as `target`") Optional<String> name
    ) {}

    /**
     * @param color the column that tells which bar a row is of, when {@code y} is one column for all of them
     * @param share whether each is drawn as its part of the whole
     * @param apart whether each has a chart of its own
     */
    record Bars(About about, String x, List<String> y, Optional<String> color, boolean stacked, boolean share, boolean apart, List<Level> levels, Shades shades, Rows rows) implements Chart {}
    /** The same, for lines. */
    record Lines(About about, String x, List<String> y, Optional<String> color, boolean stacked, boolean apart, List<Level> levels, Shades shades, Rows rows) implements Chart {}
    record Points(About about, String x, String y, Optional<String> color, Shades shades, Optional<String> size, Rows rows) implements Chart {}
    /**
     * @param name with columns, as in {@code {town} {temperature} °C}
     * @param pictogram the name of one, an emoji, or a column that has either as in {@code {kind}}
     */
    record Places(About about, String latitude, String longitude, Optional<String> name, String pictogram, Optional<String> color, Shades shades, Rows rows) implements Chart {}
    /** A circle for each row, whose surface is what {@code size} has. */
    record Bubbles(About about, String latitude, String longitude, String size, Optional<String> name, Optional<String> color, Shades shades, Rows rows) implements Chart {}
    /**
     * @param color what the shades are of: {@code rows}, or an average
     * @param width of each, in degrees of longitude
     * @param rows those of {@link Honeycomb#cells}
     */
    record Hexagons(About about, String color, double width, Scale scale, Shades shades, Rows rows) implements Chart {}
    /**
     * @param area the column that tells which area a row is about
     * @param codes for each of its values, the code of the area
     * @param unknown some of the values that aren't an area. Their rows are left out
     */
    record Areas(About about, Borders borders, String area, Map<String, String> codes, List<String> unknown, String color, Scale scale, Shades shades, Rows rows) implements Chart {}
    /** Each row is a line from a place to another one, as wide as what {@code size} has. */
    record Routes(About about, String fromLatitude, String fromLongitude, String toLatitude, String toLongitude, Optional<String> fromName, Optional<String> toName, Optional<String> size, Optional<String> color, Shades shades, Rows rows) implements Chart {}
    /** @param color the column that tells which line a row is of. Without it, there is only one */
    record Paths(About about, String latitude, String longitude, Optional<String> color, Shades shades, Rows rows) implements Chart {}
    /**
     * Each row is a link between two things, which are drawn once whatever the number of their links.
     *
     * @param fromName what the first one is called, if {@code from} isn't its name
     * @param fromImage the address of a picture of it
     * @param link the column that tells what a link is
     */
    record Links(About about, String from, String to, Optional<String> fromName, Optional<String> toName, Optional<String> fromImage, Optional<String> toImage, Optional<String> link, Layout layout, Shades shades, Rows rows) implements Chart {}
    /** Each row is where its two values meet. */
    record Cells(About about, String x, String y, String color, Shades shades, Rows rows) implements Chart {}
    /** @param rows those of {@link Spread#ranges}, for the numbers of {@code x} */
    record Ranges(About about, String x, Shades shades, Rows rows) implements Chart {}
    /** @param rows those of {@link Spread#boxes}, for the numbers of {@code x} */
    record Boxes(About about, String x, String by, Shades shades, Rows rows) implements Chart {}
    /** The numbers of the first row, to read rather than to compare. */
    record Figures(About about, List<String> y, Rows rows) implements Chart {}
}
