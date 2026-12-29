package com.noleme.flow.playground.module.chart;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Charts of a table. They are data, which the page draws. The columns that a flow doesn't name are found by what they hold.
 */
public record ChartModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "chart");
    }

    @Override
    public String description()
    {
        return "Draws charts, maps and networks from a table.\n\n- Keep a chart with `flow.collect` or `flow.sample`, and it shows in the results of the run.\n- Every setting is optional: the columns that you don't name are picked by what they contain.\n- Filter, compute or sort beforehand with `dflib.query`.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M4 4v16h16M8 16v-4M12 16V8M16 16v-6"));
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        var most = ChartProperties.DEFAULT;
        var rows = String.format(Locale.ROOT, "the first %,d rows", most.rows());
        return List.of(
            NodeType.of("bar", "Draws a bar for each row, side by side or stacked. Bars are horizontal for names, and vertical for dates and numbers. Shows the first " + most.bars() + " rows", ChartDrawBars.class),
            NodeType.of("line", "Draws a line for each numeric column, or stacked areas, such as a rate day after day. Shows " + rows, ChartDrawLines.class),
            NodeType.of("scatter", "Draws a dot for each row, to see how two numbers relate. Shows " + rows, ChartDrawScatter.class),
            NodeType.of("distribution", "Shows how the values of a numeric column are spread: a histogram, or a box plot for each group. Uses all the rows", ChartDrawDistribution.class),
            NodeType.of("heatmap", "Shades a cell where two columns meet, such as the orders by day and hour. Shows " + rows, ChartDrawHeatMap.class),
            NodeType.of("number", "Shows the numbers of the first row in large type, such as a total", ChartDrawNumbers.class),
            NodeType.of("map", "Puts each row on a map, with a pictogram and a name. Shows " + rows + " that have a location", ChartDrawMap.class),
            NodeType.of("map-bubbles", "Draws a circle for each row on a map, larger for a larger number, such as the population of cities. Shows " + rows + " that have a location", ChartDrawMapBubbles.class),
            NodeType.of("map-density", "Shows where most rows are on a map, with shaded hexagons. For many places, or for the average of a number around each. Uses all the rows", ChartDrawMapDensity.class),
            NodeType.of("map-areas", "Shades countries or French departments by a number, with one row for each. The borders are built in: the table only needs a code or a name", ChartDrawMapAreas.class),
            NodeType.of("map-links", "Draws each row as a line between two places on a map, such as flights. Shows the first " + most.links() + " rows", ChartDrawMapLinks.class),
            NodeType.of("map-path", "Draws the way that something went on a map, from place to place in the order of the rows. Shows " + rows, ChartDrawMapPath.class),
            NodeType.of("network", "Draws each row as a link between two things, such as who influenced whom. Shows the first " + most.links() + " links", ChartDrawNetwork.class)
        );
    }
}
