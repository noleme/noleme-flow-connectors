package com.noleme.flow.playground.module.chart;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.type.NodeType.Port;
import com.noleme.flow.playground.module.chart.Chart.Bars;
import com.noleme.flow.playground.module.chart.Chart.Boxes;
import com.noleme.flow.playground.module.chart.Chart.Cells;
import com.noleme.flow.playground.module.chart.Chart.Figures;
import com.noleme.flow.playground.module.chart.Chart.Lines;
import com.noleme.flow.playground.module.chart.Chart.Layout;
import com.noleme.flow.playground.module.chart.Chart.Links;
import com.noleme.flow.playground.module.chart.Chart.Places;
import com.noleme.flow.playground.module.chart.Chart.Points;
import com.noleme.flow.playground.module.chart.Chart.Rows;
import org.dflib.DataFrame;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChartModuleTest
{
    private static final DataFrame DAYS = DataFrame.foldByRow("day", "visits", "refunds").of(LocalDate.of(2026, 12, 24), 120, 3, LocalDate.of(2026, 12, 25), 80, 60);
    private static final DataFrame SALES = DataFrame.foldByRow("month", "shop", "sales").of("2026-01", "Rennes", 5, "2026-01", "Brest", 3, "2026-02", "Rennes", 6);
    private static final DataFrame EMPTY = DataFrame.foldByRow("day", "visits").of();

    @Test
    void aChartOnlyHasTheColumnsThatItNames() throws Exception
    {
        var table = DataFrame.foldByRow("town", "population", "wind", "other").of("Rennes", 230_890L, 12.5, "x", "Fougères", null, 3.0, "y");
        var chart = draw(table, "chart.bar, config: { x: town, y: [population], title: Towns, tooltip: '**{town}** {wind} km/h' }");

        /* The second one has no population: the bar is missing, and its name is there */
        assertEquals(new Rows(List.of(Map.of("town", "Rennes", "population", 230_890L, "wind", 12.5), Map.of("town", "Fougères", "wind", 3.0)), 2), chart.rows());
    }

    @Test
    void thePageIsToldWhichChartItIs() throws Exception
    {
        var table = DataFrame.foldByRow("day", "rate").of(LocalDate.of(2026, 12, 24), new BigDecimal("1.1787"));
        var chart = draw(table, "chart.line, config: { x: day, y: [rate], unit: $, levels: [{ at: 1, name: par }] }");

        assertEquals("""
            {"type":"lines","about":{"title":null,"tooltip":null,"unit":"$"},"x":"day","y":["rate"],"color":null,"stacked":false,"apart":false,\
            "levels":[{"at":1.0,"name":"par"}],"shades":"BLUE","rows":{"shown":[{"day":"2026-12-24","rate":1.1787}],"total":1}}""",
            Formats.JSON.valueToTree(chart).toString()
        );
    }

    @Test
    void aPlaceMayBeInsideAValue() throws Exception
    {
        var centre = Formats.JSON.readTree("""
            {"type": "Point", "coordinates": [-1.68, 48.11]}""");
        var table = DataFrame.foldByRow("name", "kind", "centre").of("Rennes", "building", centre, "nowhere", "home", null);
        var chart = draw(table, "chart.map, config: { latitude: centre.coordinates.1, longitude: centre.coordinates.0, name: 'in {name}', pictogram: '{kind}' }");

        assertEquals(2, chart.rows().total());
        assertEquals("""
            [{"name":"Rennes","kind":"building","centre.coordinates.1":48.11,"centre.coordinates.0":-1.68}]""", Formats.JSON.valueToTree(chart.rows().shown()).toString());
    }

    @Test
    void theNumbersOfAFileAreTexts() throws Exception
    {
        var table = DataFrame.foldByRow("depth", "magnitude").of("10.5", "4.5", "", "5", "33", Double.NaN);
        var chart = draw(table, "chart.scatter, config: { x: depth, y: magnitude }");

        assertEquals(List.of(Map.of("depth", new BigDecimal("10.5"), "magnitude", new BigDecimal("4.5"))), chart.rows().shown());
        assertEquals("the column place is drawn as a number, but row 1 has Rennes", refusal(DataFrame.foldByRow("place").of("Rennes"), "chart.scatter, config: { x: place, y: place }"));
        assertEquals("the column shop is drawn as a number, but row 1 has Rennes. Those with numbers are sales", refusal(SALES, "chart.bar, config: { y: [shop] }"));
    }

    /* Those have shades, and names have a colour each */
    @Test
    void theColourIsANumberWhenItsColumnOnlyHasNumbers() throws Exception
    {
        var towns = DataFrame.foldByRow("lat", "lon", "temperature", "sky").of("48.1", "-1.7", "11.4", "cloud", "43.3", "5.4", "12.5", "sun");
        for (var type : List.of("chart.map, config: { color: ", "chart.scatter, config: { x: lat, y: lon, color: "))
        {
            assertEquals(new BigDecimal("11.4"), draw(towns, type + "temperature }").rows().shown().getFirst().get("temperature"), type);
            assertEquals("cloud", draw(towns, type + "sky }").rows().shown().getFirst().get("sky"), type);
        }
    }

    @Test
    void aColumnThatIsNotThereIsNamed() throws Exception
    {
        var table = DataFrame.foldByRow("town", "wind").of("Rennes", 3);
        assertEquals("the table has no column rain. It has town, wind", refusal(table, "chart.bar, config: { x: town, y: [wind], tooltip: '{rain} mm' }"));

        /* What a list without any item makes: there is nothing to draw, which isn't a mistake */
        assertEquals(new Rows(List.of(), 0), draw(DataFrame.empty(), "chart.bar, config: { x: town, y: [wind] }").rows());
        for (var type : List.of("bar", "line", "scatter", "map", "heatmap", "distribution", "number"))
        {
            assertEquals(new Rows(List.of(), 0), draw(DataFrame.empty(), "chart." + type).rows(), type);
            assertEquals(new Rows(List.of(), 0), draw(EMPTY, "chart." + type).rows(), type);
        }
    }

    @Test
    void whatCannotBeDrawnIsToldByTheCheck()
    {
        assertEquals("y has 1 to 8 columns", problem("chart.bar, config: { x: town, y: [] }"));
        assertEquals("y has 1 to 8 columns", problem("chart.line, config: { x: day, y: [a, b, c, d, e, f, g, h, i] }"));
        assertEquals("color is for a table with its numbers in one column, but y has 2", problem("chart.line, config: { y: [a, b], color: c }"));
        assertEquals("apart can't be used with stacked or share", problem("chart.bar, config: { share: true, apart: true }"));
        assertEquals("step is more than 0", problem("chart.distribution, config: { step: 0 }"));
    }

    @Test
    void aLongTableIsCut() throws Exception
    {
        var table = DataFrame.foldByRow("n").of(IntStream.range(0, 6_000).boxed().toArray());
        assertEquals(5_000, draw(table, "chart.scatter, config: { x: n, y: n }").rows().shown().size());
        assertEquals(6_000, draw(table, "chart.scatter, config: { x: n, y: n }").rows().total());
        assertEquals(200, draw(table, "chart.bar, config: { x: n, y: [n] }").rows().shown().size());

        /* 200 places along with all that is there, rather than 200 rows */
        var several = DataFrame.foldByRow("day", "shop", "sales").of(IntStream.range(0, 900).boxed().flatMap(i -> List.<Object>of("d" + i % 300, "s" + i / 300, i).stream()).toArray());
        assertEquals(600, draw(several, "chart.bar").rows().shown().size());
    }

    @Test
    void theColumnsOfBarsAndLinesAreFound() throws Exception
    {
        var days = assertInstanceOf(Lines.class, draw(DAYS, "chart.line"));
        assertEquals("day", days.x());
        assertEquals(List.of("visits", "refunds"), days.y());
        assertEquals(Optional.empty(), days.color());

        var sales = assertInstanceOf(Bars.class, draw(SALES, "chart.bar"));
        assertEquals("month", sales.x());
        assertEquals(List.of("sales"), sales.y());
        assertEquals(Optional.of("shop"), sales.color());
        assertEquals(Optional.of("shop"), assertInstanceOf(Lines.class, draw(SALES, "chart.line, config: { y: [sales] }")).color());
        assertEquals("shop", assertInstanceOf(Bars.class, draw(SALES, "chart.bar, config: { color: month }")).x());
        /* A flow that names both is drawn as it says */
        assertEquals(Optional.empty(), assertInstanceOf(Bars.class, draw(SALES, "chart.bar, config: { x: month, y: [sales] }")).color());
    }

    @Test
    void anIdOrAYearIsNotMeasured() throws Exception
    {
        var products = assertInstanceOf(Bars.class, draw(DataFrame.foldByRow("id", "category_id", "code", "name", "price").of(1, 7, "007", "lamp", "12.5", 2, 7, "012", "desk", "140"), "chart.bar, config: { apart: false }"));
        assertEquals("code", products.x());
        assertEquals(List.of("price"), products.y());

        var years = assertInstanceOf(Lines.class, draw(DataFrame.foldByRow("sales", "year").of(10, 2025, 12, 2026), "chart.line"));
        assertEquals("year", years.x());
        assertEquals(List.of("sales"), years.y());
        assertEquals("id", assertInstanceOf(Bars.class, draw(DataFrame.foldByRow("id", "price").of(1, 12.5), "chart.bar")).x());
    }

    @Test
    void whatTheTableHasIsToldWhenNoColumnSuits()
    {
        var table = DataFrame.foldByRow("day", "shop").of("2026-12-24", "Rennes");
        assertEquals("no column of the table fits y: name one. It has day (dates), shop (texts)", refusal(table, "chart.bar"));
        assertEquals("no column of the table fits y: name one. It has month (dates), shop (texts), sales (numbers)", refusal(SALES, "chart.scatter"));
        assertEquals("no column of the table fits latitude: name one. It has day (dates), shop (texts)", refusal(table, "chart.map"));
    }

    @Test
    void columnsOfFarApartNumbersHaveAChartEach() throws Exception
    {
        var table = DataFrame.foldByRow("day", "visits", "orders").of("2026-12-24", 12_000, 130, "2026-12-25", 9_000, null);
        assertTrue(assertInstanceOf(Lines.class, draw(table, "chart.line")).apart());
        assertFalse(assertInstanceOf(Lines.class, draw(table, "chart.line, config: { y: [visits, orders] }")).apart());
        assertFalse(assertInstanceOf(Bars.class, draw(table, "chart.bar, config: { stacked: true }")).apart());
        assertFalse(assertInstanceOf(Lines.class, draw(DAYS, "chart.line")).apart());
    }

    @Test
    void theColumnsOfTheOthersAreFound() throws Exception
    {
        var orders = DataFrame.foldByRow("weekday", "hour", "customers", "orders").of("Mon", 9, 3, 4, "Mon", 10, 5, 8);
        var cells = assertInstanceOf(Cells.class, draw(orders, "chart.heatmap"));
        assertEquals(List.of("hour", "weekday", "orders"), List.of(cells.x(), cells.y(), cells.color()));

        var points = assertInstanceOf(Points.class, draw(orders, "chart.scatter"));
        assertEquals(List.of("customers", "orders"), List.of(points.x(), points.y()));

        var places = assertInstanceOf(Places.class, draw(DataFrame.foldByRow("name", "Lat", "lng").of("Rennes", 48.11, -1.68), "chart.map"));
        assertEquals(List.of("Lat", "lng"), List.of(places.latitude(), places.longitude()));

        var figures = assertInstanceOf(Figures.class, draw(orders, "chart.number"));
        assertEquals(List.of("customers", "orders"), figures.y());
        assertEquals(new Rows(List.of(Map.of("customers", 3, "orders", 4)), 2), figures.rows());
    }

    @Test
    void allTheRowsCountInAHistogram() throws Exception
    {
        var table = DataFrame.foldByRow("n").of(IntStream.range(0, 6_000).boxed().toArray());
        assertEquals("""
            {"shown":[{"from":0,"to":2500,"rows":2500},{"from":2500,"to":5000,"rows":2500},{"from":5000,"to":7500,"rows":1000}],"total":6000}""",
            Formats.JSON.valueToTree(draw(table, "chart.distribution, config: { step: 2500 }").rows()).toString()
        );
        assertEquals(30, draw(table, "chart.distribution").rows().shown().size());
        assertEquals("a step of 0.5 makes 6000 ranges, but a chart has 200 at most", refusal(table, "chart.distribution, config: { step: 0.5 }"));
    }

    @Test
    void theRangesOfAHistogramAreRound() throws Exception
    {
        /* One under zero, and one that a double can't hold */
        var table = DataFrame.foldByRow("x").of(-0.05, 0.3, "0.1", null, 0.35, 0.9);
        assertEquals("-0.2 to 0.0: 1, 0.0 to 0.2: 1, 0.2 to 0.4: 2, 0.8 to 1.0: 1", ranges(table, "chart.distribution"));
        assertEquals("-0.1 to 0.0: 1, 0.1 to 0.2: 1, 0.3 to 0.4: 2, 0.9 to 1.0: 1", ranges(table, "chart.distribution, config: { step: 0.1 }"));
        /* A whole number has a range of its own at least */
        assertEquals("1 to 2: 2, 2 to 3: 1", ranges(DataFrame.foldByRow("x").of(1, 1, 2), "chart.distribution"));
        assertEquals("7 to 8: 3", ranges(DataFrame.foldByRow("x").of(7, 7, 7), "chart.distribution"));
    }

    @Test
    void aBoxTellsWhereTheMiddleHalfIs() throws Exception
    {
        var table = DataFrame.foldByRow("shop", "wait").of("Rennes", 1, "Brest", 9, "Rennes", 2, "Rennes", 3, "Rennes", 4, "Rennes", 10, null, 5, "Brest", null);
        var chart = assertInstanceOf(Boxes.class, draw(table, "chart.distribution, config: { by: shop }"));
        assertEquals("wait", chart.x());
        assertEquals("""
            [{"name":"Rennes","rows":5,"lowest":1.0,"quarter":2.0,"median":3.0,"three quarters":4.0,"highest":10.0},\
            {"name":"Brest","rows":1,"lowest":9.0,"quarter":9.0,"median":9.0,"three quarters":9.0,"highest":9.0}]""",
            Formats.JSON.valueToTree(chart.rows().shown()).toString()
        );
    }

    private static String ranges(DataFrame table, String step) throws Exception
    {
        return draw(table, step).rows().shown().stream().map(range -> range.get("from") + " to " + range.get("to") + ": " + range.get("rows")).collect(Collectors.joining(", "));
    }

    /** @param step as a flow has it: its type, and its settings */
    @Test
    void aNetworkFindsItsEndsAndTheirNames() throws Exception
    {
        var links = DataFrame.foldByRow("from", "from_name", "link", "link_name", "to", "to_name", "other").of("Q1", "Ada", "P22", "father", "Q2", "Byron", 1, "Q2", null, "P40", "child", null, null, 2);
        var network = assertInstanceOf(Links.class, draw(links, "chart.network"));
        assertEquals(List.of("from", "to", "from_name", "to_name", "link_name"), List.of(network.from(), network.to(), network.fromName().orElseThrow(), network.toName().orElseThrow(), network.link().orElseThrow()));
        /* The second one leads to nothing */
        assertEquals(new Rows(List.of(Map.of("from", "Q1", "to", "Q2", "from_name", "Ada", "to_name", "Byron", "link_name", "father")), 2), network.rows());

        var plain = assertInstanceOf(Links.class, draw(DataFrame.foldByRow("a", "b").of("x", "y"), "chart.network, config: { from: a, to: b }"));
        assertEquals(List.of(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()), List.of(plain.fromName(), plain.toName(), plain.fromImage(), plain.link()));
        var pictured = assertInstanceOf(Links.class, draw(DataFrame.foldByRow("source", "source_image", "target", "photo").of("x", "https://example.org/x.jpg", "y", null), "chart.network, config: { toImage: photo, layout: LEVELS }"));
        assertEquals(List.of("source_image", "photo"), List.of(pictured.fromImage().orElseThrow(), pictured.toImage().orElseThrow()));
        assertEquals(List.of(Layout.FREE, Layout.LEVELS), List.of(plain.layout(), pictured.layout()));
        assertEquals("https://example.org/x.jpg", pictured.rows().shown().getFirst().get("source_image"));
        assertTrue(assertThrows(RunException.class, () -> draw(SALES, "chart.network")).getCause().getMessage().startsWith("no column of the table fits from"));
    }

    private static Chart draw(DataFrame table, String step) throws Exception
    {
        var checked = new FlowTypes(List.of(new ChartModule(), new TableModule(table))).check(FlowDefinition.ofYaml("""
            steps:
              table: { type: com.acme.tables.given }
              chart: { in: table, type: %s }
              shown: { type: flow.collect, in: chart, config: { name: chart } }
            """.formatted(step)));
        if (!checked.problems().isEmpty())
            throw new InvalidFlow(checked.problems());
        return (Chart) Flow.createPipeline(checked.build(FlowTypes.FLOW.with((_, _) -> {}))).run().get("chart");
    }

    private static String refusal(DataFrame table, String step)
    {
        return assertThrows(RunException.class, () -> draw(table, step)).getCause().getMessage();
    }

    private static String problem(String step)
    {
        return assertThrows(InvalidFlow.class, () -> draw(EMPTY, step)).problems().stream().map(Problem::message).collect(Collectors.joining());
    }

    /** Gives a table that a test makes, as a file or a database would. */
    private record TableModule(DataFrame table) implements FlowModule<None>
    {
        @Override
        public ModuleName name()
        {
            return ModuleName.of("com.acme", "tables");
        }

        @Override
        public String description()
        {
            return "A table";
        }

        @Override
        public Class<None> needs()
        {
            return None.class;
        }

        @Override
        public List<NodeType<None, ?>> types()
        {
            return List.of(new NodeType<>("given", "The table of the test", Kind.FROM, List.of(), List.of(new Port("value", DataFrame.class)), None.class, (_, _, _) -> Flow.from(() -> this.table)));
        }
    }
}
