package com.noleme.flow.connect.tablesaw;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.nio.charset.Charset;
import java.util.List;
import java.util.Optional;

/**
 * What a CSV looks like and what a table keeps of it, for {@link FlowTablesaw#readCsv(TableProperties)}. It can be a JSON file,
 * read with {@code FlowJson.parse(TableProperties.class)}:
 * <pre>{@code
 * {
 *     "separator": ";",
 *     "charset": "windows-1252",
 *     "columns": [
 *         {"header": "Montant", "name": "amount", "type": "LONG"},
 *         {"header": "Date", "name": "at", "type": "LOCAL_DATE"}
 *     ]
 * }
 * }</pre>
 * What is absent is as Tablesaw has it by default.
 *
 * @param name the name of the table
 * @param charset UTF-8 by default
 * @param hasHeader true by default. Without a header, columns are found by their index
 * @param columnCount how many columns the file has. Only one without a header needs it, if its last column isn't described
 * @param columns those that the table keeps, found by their header or by their index. Without any, it keeps all of them, as text
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record TableProperties(
    Optional<String> name,
    Optional<Charset> charset,
    Optional<Character> separator,
    Optional<Character> quoteChar,
    Optional<Integer> maxCharsPerColumn,
    Optional<Boolean> hasHeader,
    Optional<Integer> columnCount,
    List<ColumnProperties> columns
)
{
    public TableProperties
    {
        columns = columns == null ? List.of() : List.copyOf(columns);
        long indexed = columns.stream().filter(column -> column.index().isPresent()).count();
        if (indexed > 0 && indexed < columns.size())
            throw new IllegalArgumentException("columns are found by their index or by their header, not some by one and some by the other: " + places(columns));
        if (!hasHeader.orElse(true) && indexed < columns.size())
            throw new IllegalArgumentException("without a header, columns need an index: " + places(columns));
        if (columns.stream().map(ColumnProperties::place).distinct().count() < columns.size())
            throw new IllegalArgumentException("a column is described twice: " + places(columns));
    }

    public static TableProperties of(ColumnProperties... columns)
    {
        return new TableProperties(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(columns));
    }

    public TableProperties withCharset(Charset charset)
    {
        return new TableProperties(this.name, Optional.of(charset), this.separator, this.quoteChar, this.maxCharsPerColumn, this.hasHeader, this.columnCount, this.columns);
    }

    public TableProperties withoutHeader()
    {
        return new TableProperties(this.name, this.charset, this.separator, this.quoteChar, this.maxCharsPerColumn, Optional.of(false), this.columnCount, this.columns);
    }

    boolean isByIndex()
    {
        return this.columns.stream().anyMatch(column -> column.index().isPresent());
    }

    static List<String> places(List<ColumnProperties> columns)
    {
        return columns.stream().map(ColumnProperties::place).toList();
    }
}
