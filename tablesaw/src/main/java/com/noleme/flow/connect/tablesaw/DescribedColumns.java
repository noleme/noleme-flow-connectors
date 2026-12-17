package com.noleme.flow.connect.tablesaw;

import tech.tablesaw.api.ColumnType;
import tech.tablesaw.api.Table;
import tech.tablesaw.io.csv.CsvReadOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Finds the columns of a description in one CSV.
 */
final class DescribedColumns
{
    private final TableProperties properties;
    /* Those of the file, in its order */
    private final List<String> headers = new ArrayList<>();
    private final List<ColumnProperties> found = new ArrayList<>();
    private final List<ColumnProperties> kept = new ArrayList<>();

    DescribedColumns(TableProperties properties)
    {
        this.properties = properties;
    }

    void describe(CsvReadOptions.Builder csv)
    {
        this.properties.name().ifPresent(csv::tableName);
        this.properties.separator().ifPresent(csv::separator);
        this.properties.quoteChar().ifPresent(csv::quoteChar);
        this.properties.maxCharsPerColumn().ifPresent(csv::maxCharsPerColumn);

        if (this.properties.hasHeader().orElse(true))
        {
            /* Of two columns with the same header, Tablesaw would read the first one, whichever is asked for */
            csv.allowDuplicateColumnNames(this.properties.isByIndex());
            csv.columnTypes(this::typeOfNext);
        }
        /* Tablesaw needs to be told how many there are */
        else {
            int described = this.properties.columns().stream().mapToInt(column -> column.index().orElseThrow() + 1).max().orElse(0);
            int count = Math.max(described, this.properties.columnCount().orElse(0));
            if (count == 0)
                throw new IllegalArgumentException("column_count is missing: the CSV has no header, and no column is described");
            csv.header(false);
            csv.columnTypes(IntStream.range(0, count).mapToObj(i -> this.typeOfNext("C" + i)).toArray(ColumnType[]::new));
        }
    }

    /* Tablesaw asks for each column of the header once, in the order of the file */
    private ColumnType typeOfNext(String header)
    {
        int index = this.headers.size();
        boolean isKnown = this.headers.contains(header);
        this.headers.add(header);
        if (this.properties.columns().isEmpty())
            return ColumnType.STRING;

        var column = this.properties.columns().stream().filter(one -> one.isAt(index, header)).findFirst();
        column.ifPresent(this.found::add);
        if (column.isEmpty() || column.get().type() == ColumnType.SKIP)
            return ColumnType.SKIP;
        /* It would read the first one twice. Those with the same header got a number, which another one may have already */
        if (isKnown)
            throw new IllegalArgumentException("the CSV has several columns " + header + (this.properties.isByIndex() ? ": " : ", so the description has to tell their index: ") + this.headers);
        this.kept.add(column.get());
        return column.get().type();
    }

    /**
     * Gives the columns that were read the names of the description.
     */
    Table name(Table table)
    {
        var missing = this.properties.columns().stream().filter(column -> !this.found.contains(column)).toList();
        if (!missing.isEmpty())
            throw new IllegalArgumentException("missing columns " + TableProperties.places(missing) + " in " + this.headers);
        for (int i = 0; i < this.kept.size(); i++)
            this.kept.get(i).name().ifPresent(table.column(i)::setName);
        /* It refuses two columns with the same name */
        return Table.create(table.name(), table.columns());
    }
}
