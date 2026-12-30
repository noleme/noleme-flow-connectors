package com.noleme.flow.connect.tablesaw.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import tech.tablesaw.api.Table;

import java.util.List;

/**
 * Sorts the rows of a table.
 */
public record TablesawSortRows(
    @JsonPropertyDescription("The columns to sort by, most important first. Start a name with `-` for descending order") List<String> by
) implements Transformer<Table, Table> {
    public TablesawSortRows
    {
        by = List.copyOf(by);
    }

    @Override
    public Table transform(Table table)
    {
        return table.sortOn(this.by.toArray(String[]::new));
    }
}
