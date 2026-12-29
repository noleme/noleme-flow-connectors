package com.noleme.flow.connect.tablesaw.module;

import com.noleme.flow.connect.module.item.Rows;
import com.noleme.flow.connect.module.item.RowsReader;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import tech.tablesaw.api.Table;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The rows of Tablesaw's tables. */
public final class TablesawRows implements RowsReader
{
    @Override
    public Optional<Rows> read(Object value)
    {
        return value instanceof Table table ? Optional.of(new Rows(table.rowCount(), most -> first(table, most))) : Optional.empty();
    }

    private static List<Map<String, Object>> first(Table table, int most)
    {
        var rows = new ArrayList<Map<String, Object>>();
        for (var row : table.first(Math.min(most, table.rowCount())))
            rows.add(FlowTablesaw.asMap(row));
        return rows;
    }
}
