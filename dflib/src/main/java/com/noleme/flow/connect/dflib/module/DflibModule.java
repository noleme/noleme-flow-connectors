package com.noleme.flow.connect.dflib.module;

import com.noleme.flow.connect.dflib.slice.DflibOneDataFrame;
import com.noleme.flow.connect.dflib.step.DflibFilterRows;
import com.noleme.flow.connect.dflib.step.DflibGatherTable;
import com.noleme.flow.connect.dflib.step.DflibGroupRows;
import com.noleme.flow.connect.dflib.step.DflibJoinTables;
import com.noleme.flow.connect.dflib.step.DflibListRows;
import com.noleme.flow.connect.dflib.step.DflibQueryTable;
import com.noleme.flow.connect.dflib.step.DflibReadCsv;
import com.noleme.flow.connect.dflib.step.DflibReadJson;
import com.noleme.flow.connect.dflib.step.DflibRequireColumns;
import com.noleme.flow.connect.dflib.step.DflibSelectColumns;
import com.noleme.flow.connect.dflib.step.DflibSortRows;
import com.noleme.flow.connect.dflib.step.DflibStackTables;
import com.noleme.flow.connect.dflib.step.DflibStreamRows;
import com.noleme.flow.connect.dflib.step.DflibToTable;
import com.noleme.flow.connect.dflib.step.DflibWriteCsv;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;

/**
 * Tables of DFLib, and its expressions: they are written in the flow, and read as it is checked.
 */
public record DflibModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "dflib");
    }

    @Override
    public String description()
    {
        return "Works on tables in memory with DFLib: filter, compute, group, join and sort, with expressions written in the flow.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 16.5h7M16.5 13v7"));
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
            NodeType.of("read-csv", "Reads a CSV as a table", DflibReadCsv.class),
            NodeType.of("one-table", "Reads several CSV files into one table", DflibOneDataFrame.class),
            NodeType.of("read-json", "Reads a JSON list as a table, with a column for each field", DflibReadJson.class),
            NodeType.of("table", "Turns a list into a table, with a column for each field", DflibToTable.class),
            NodeType.of("table-all", "Turns the items of a stream into a table, with a column for each field. Gives nothing if the stream is empty", DflibGatherTable.class),
            NodeType.of("require-columns", "Fails if a table is missing one of these columns", DflibRequireColumns.class),
            NodeType.of("query", "Filters, computes, groups, sorts and limits a table, in that order. Each part is optional", DflibQueryTable.class),
            NodeType.of("where", "Keeps the rows that match a condition", DflibFilterRows.class),
            NodeType.of("select", "Keeps some columns, or computes new ones", DflibSelectColumns.class),
            NodeType.of("aggregate", "Groups rows and computes values for each group, such as a total by customer", DflibGroupRows.class),
            NodeType.of("sort", "Sorts the rows of a table", DflibSortRows.class),
            NodeType.of("join", "Joins two tables on the columns that have the same values, or side by side, row by row", DflibJoinTables.class, "table", "other"),
            NodeType.of("concat", "Stacks the tables of a stream into one. Columns that some tables lack are left empty for them. Gives nothing if the stream is empty", DflibStackTables.class),
            NodeType.of("rows", "Streams the rows of a table", DflibStreamRows.class),
            NodeType.of("list", "Turns a table into a list of items", DflibListRows.class),
            NodeType.of("write-csv", "Writes a table as a CSV", DflibWriteCsv.class)
        );
    }
}
