package com.noleme.flow.playground.module.chart;

/**
 * How much a chart shows.
 *
 * @param columns how many columns with numbers, or how many colors: the page has as many that can be told from one another
 * @param bars how many bars, or groups
 * @param cellsAlong how many cells on a side of a heat map
 * @param rows how many rows for the others. Those that tell what is in each column, too: looking at more takes long, and would hardly tell more
 * @param links how many links of a network. More of them are a ball of lines, which tells nothing
 * @param ranges how many ranges of a histogram
 * @param farApart how many times larger than another one a column has to be, to have a chart of its own. The other would be hardly more than a
 *                 flat line under it
 */
record ChartProperties(int columns, int bars, int cellsAlong, int rows, int links, int ranges, int farApart)
{
    static final ChartProperties DEFAULT = new ChartProperties(8, 200, 500, 5_000, 500, 200, 10);
}
