package com.noleme.flow.connect.tablesaw.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.tablesaw.ColumnProperties;
import tech.tablesaw.api.ColumnType;

import java.util.Optional;

/**
 * A column of a CSV: its name in the table, its type, and where it is in the file.
 */
public record TablesawColumn(
    String name,
    @JsonProperty(defaultValue = "TEXT") Type type,
    @JsonPropertyDescription("The name of the column in the file, if it differs") Optional<String> header,
    @JsonPropertyDescription("The position of the column in the file, from 0, instead of its name") Optional<Integer> index
)
{
    public enum Type
    {
        TEXT(ColumnType.STRING), INTEGER(ColumnType.LONG), NUMBER(ColumnType.DOUBLE), BOOLEAN(ColumnType.BOOLEAN), DATE(ColumnType.LOCAL_DATE), DATE_TIME(ColumnType.LOCAL_DATE_TIME);

        private final ColumnType type;

        Type(ColumnType type)
        {
            this.type = type;
        }
    }

    ColumnProperties properties()
    {
        return new ColumnProperties(this.type.type, Optional.of(this.name), this.index, this.header);
    }
}
