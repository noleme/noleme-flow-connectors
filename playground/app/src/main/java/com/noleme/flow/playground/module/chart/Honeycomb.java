package com.noleme.flow.playground.module.chart;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Places grouped in hexagons, which are as wide everywhere on a map as the page draws it. It's computed here, as all the rows of a table
 * count, and the page only has some.
 *
 * @param width of each, in degrees of longitude
 * @param cells the middle of each as {@code latitude} and {@code longitude}, how many {@code rows} it has, and their average if there is a value
 */
record Honeycomb(double width, List<Map<String, Object>> cells)
{
    static final String ROWS = "rows";
    /* How many are side by side, over the whole of what there is */
    private static final int ACROSS = 40;
    /* The page doesn't draw further north or south */
    private static final double FURTHEST = 85;
    /* For places that are all the same one: about a kilometre */
    private static final double LEAST = 0.01;
    private static final double BETWEEN_LINES = Math.sqrt(3) / 2;

    static Honeycomb over(List<Map<String, Object>> rows, String latitude, String longitude, Optional<String> value)
    {
        var points = rows.stream().map(row -> Point.of(number(row, latitude), number(row, longitude))).toList();
        var across = points.stream().mapToDouble(Point::x).summaryStatistics();
        var up = points.stream().mapToDouble(Point::y).summaryStatistics();
        double width = points.isEmpty() ? LEAST : Math.max(LEAST, Math.max(across.getMax() - across.getMin(), up.getMax() - up.getMin()) / ACROSS);

        var byCell = new LinkedHashMap<Point, List<Map<String, Object>>>();
        for (int i = 0; i < rows.size(); i++)
            byCell.computeIfAbsent(middle(points.get(i), width), _ -> new ArrayList<>()).add(rows.get(i));
        return new Honeycomb(width, byCell.entrySet().stream().map(cell -> cell(cell.getKey(), cell.getValue(), value)).toList());
    }

    static String averageOf(String value)
    {
        return "average " + value;
    }

    /** That of the hexagon where it is: the nearest one, on the line under it or on the one over it. Every other line is half a hexagon further. */
    private static Point middle(Point point, double width)
    {
        long line = (long) Math.floor(point.y() / (width * BETWEEN_LINES));
        var under = middle(point, width, line);
        var over = middle(point, width, line + 1);
        return point.to(under) <= point.to(over) ? under : over;
    }

    private static Point middle(Point point, double width, long line)
    {
        double shift = Math.floorMod(line, 2) * 0.5;
        return new Point((Math.round(point.x() / width - shift) + shift) * width, line * width * BETWEEN_LINES);
    }

    private static Map<String, Object> cell(Point middle, List<Map<String, Object>> rows, Optional<String> value)
    {
        var cell = new LinkedHashMap<String, Object>();
        cell.put("latitude", middle.latitude());
        cell.put("longitude", middle.x());
        cell.put(ROWS, rows.size());
        value.ifPresent(name -> cell.put(averageOf(name), rows.stream().collect(Collectors.averagingDouble(row -> number(row, name)))));
        return cell;
    }

    private static double number(Map<String, Object> row, String name)
    {
        return ((Number) row.get(name)).doubleValue();
    }

    /** On a flat map, where the unit is the degree of longitude. */
    private record Point(double x, double y)
    {
        static Point of(double latitude, double longitude)
        {
            double north = Math.toRadians(Math.clamp(latitude, -FURTHEST, FURTHEST));
            return new Point(longitude, Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + north / 2))));
        }

        double latitude()
        {
            return Math.toDegrees(2 * Math.atan(Math.exp(Math.toRadians(this.y))) - Math.PI / 2);
        }

        double to(Point other)
        {
            return Math.hypot(this.x - other.x, this.y - other.y);
        }
    }
}
