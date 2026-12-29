package com.noleme.flow.playground.module.chart;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.noleme.flow.playground.engine.activation.outcome.Drawing;

import java.util.List;
import java.util.Map;
import java.util.Optional;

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
     * @param unit of the numbers that are drawn
     */
    record About(Optional<String> title, Optional<String> tooltip, Optional<String> unit) {}

    /** @param total how many the table had: some may be left out */
    record Rows(List<Map<String, Object>> shown, int total) {}

    /** What the page has shades of, for the numbers of a column. */
    enum Shades { BLUE, ORANGE, GREEN, PINK, VIOLET, RED }

    /** Where the things of a network go: those that are linked close to one another, from left to right, or around one of them. */
    enum Layout { FREE, LEVELS, CIRCLES }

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
