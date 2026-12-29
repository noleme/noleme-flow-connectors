package com.noleme.flow.playground.module.chart;

/**
 * What the settings of several charts have in common.
 */
final class ChartSettings
{
    static final String TITLE = "The title of the chart";
    static final String TOOLTIP = "The text shown on hover, in Markdown. Use `{name}` for a column, as in `**{name}**: {bikes} bikes`, or `{place.x}` for a nested field. By default, it lists the columns that are drawn";
    static final String TOOLTIP_IMAGES = "Shows the images of `tooltip`, as in `![{name}]({photo})`, instead of links to them. `BLOCK` puts each one on a line of its own, and `LEFT` puts it on the left, with the text around it. Their addresses must be in `https`. The browser of whoever points at the chart loads them from there";
    static final String UNIT = "The unit shown next to the numbers, such as `€` or `°C`";
    static final String X = "The column for the horizontal axis: ISO dates or months, numbers or names. By default, the first column with dates, or else with text";
    static final String SEVERAL = "The columns with the numbers. They share one scale, so use the same unit. By default, all numeric columns";
    static final String EACH = "The column to color by, such as the shop, when all numbers are in one column. Rows with the same `x` and color are added up. When there are many, the largest ones keep a color and the rest are grouped. If `x` or `y` is also empty, this column is detected when `x` repeats";
    static final String APART = "Draws a small chart for each column or color, side by side. Each column then gets its own scale, which helps when units differ. By default, this happens when `y` and `levels` are empty and one column has much larger numbers than another";
    static final String LEVELS = "Reference lines across the chart, such as a target or a limit";
    static final String BASE = "The color of a single-color chart";
    static final String COLOR = "The column to color by. Numbers are shown as shades. For other values, the three most frequent ones get a color and the rest are grouped";
    static final String SHADES = "The base color for numeric shades, or for everything when no color column is set";

    static final String LATITUDE = "The column with the latitude, in degrees. By default, the one named `lat` or `latitude`";
    static final String LONGITUDE = "The column with the longitude, in degrees. By default, the one named `lon`, `lng`, `long` or `longitude`";
    static final String SCALE = "How the shades follow the numbers. `LOG` is for a few very large values, next to which all the others would look the same";

    private ChartSettings() {}
}
