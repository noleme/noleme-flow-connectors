package com.noleme.flow.connect.tablesaw.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import com.noleme.flow.connect.tablesaw.step.TablesawReadCsv;
import com.noleme.flow.slice.Slice;
import tech.tablesaw.api.StringColumn;
import tech.tablesaw.api.Table;

import java.io.InputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Optional;

/**
 * Reads each content as a table, and puts them together, in their order. A column tells which one a row comes from. If two
 * don't have the same columns, it fails: Tablesaw leaves out those that the first one doesn't have. Without any content, the
 * table has no columns either.
 */
public final class TablesawOneTable extends Slice<Contents, FlowOut<Table>>
{
    private final Transformer<InputStream, Table> read;
    private final String nameColumn;

    /**
     * @param read e.g. {@code FlowTablesaw.readCsv()}
     * @param nameColumn the column that holds the name of the content, which none of them may have already
     */
    public TablesawOneTable(Transformer<InputStream, Table> read, String nameColumn)
    {
        super("one table");
        this.read = read;
        this.nameColumn = nameColumn;
    }

    /**
     * Reads CSV files.
     *
     * @param csv how, if they have columns that aren't text, or another separator than a comma
     */
    @JsonCreator
    public TablesawOneTable(
        @JsonPropertyDescription("Adds a column with this name, which tells where each row comes from") @JsonProperty(defaultValue = "file") String nameColumn,
        Optional<TablesawReadCsv> csv
    )
    {
        this(csv.<Transformer<InputStream, Table>>map(read -> read).orElseGet(FlowTablesaw::readCsv), nameColumn);
    }

    @Override
    protected FlowOut<Table> define(Contents contents)
    {
        return contents.content()
            .pipe(this.read)
            .join(contents.name(), this::named)
            .accumulate(TablesawOneTable::append)
        ;
    }

    private Table named(Table table, String name)
    {
        if (table.containsColumn(this.nameColumn))
            throw new IllegalArgumentException(name + " has a column " + this.nameColumn + " of its own");
        return table.addColumns(StringColumn.create(this.nameColumn, Collections.nCopies(table.rowCount(), name))).setName(name);
    }

    private static Table append(Collection<Table> tables)
    {
        if (tables.isEmpty())
            return Table.create();

        var first = tables.iterator().next();
        for (var table : tables)
        {
            if (!new HashSet<>(table.columnNames()).equals(new HashSet<>(first.columnNames())))
                throw new IllegalArgumentException(table.name() + " has columns " + table.columnNames() + ", and " + first.name() + " has " + first.columnNames());
        }
        var all = first.emptyCopy();
        tables.forEach(all::append);
        return all;
    }
}
