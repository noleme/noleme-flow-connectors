package com.noleme.flow.connect.tablesaw.module;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.tablesaw.slice.TablesawOneTable;
import com.noleme.flow.connect.tablesaw.step.TablesawReadCsv;
import com.noleme.flow.connect.tablesaw.step.TablesawSortRows;
import com.noleme.flow.connect.tablesaw.step.TablesawStreamRows;
import com.noleme.flow.connect.tablesaw.step.TablesawSummarizeRows;
import com.noleme.flow.connect.tablesaw.step.TablesawWriteCsv;

import java.util.List;
import java.util.Optional;

/**
 * Tables of Tablesaw.
 */
public record TablesawModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "tablesaw");
    }

    @Override
    public String description()
    {
        return "Works on tables in memory with Tablesaw: typed CSV reading, totals and sorting.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M3 5h18v14H3zM3 10h18M3 14.5h18M9 5v14"));
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        return List.of(
            NodeType.of("read-csv", "Reads a CSV as a table. Fails if a column is missing", TablesawReadCsv.class),
            NodeType.of("one-table", "Reads several CSV files into one table", TablesawOneTable.class),
            NodeType.of("summarize", "Groups rows and computes totals, such as the amount by customer", TablesawSummarizeRows.class),
            NodeType.of("sort", "Sorts the rows of a table", TablesawSortRows.class),
            NodeType.of("rows", "Streams the rows of a table", TablesawStreamRows.class),
            NodeType.of("write-csv", "Writes a table as a CSV", TablesawWriteCsv.class)
        );
    }
}
