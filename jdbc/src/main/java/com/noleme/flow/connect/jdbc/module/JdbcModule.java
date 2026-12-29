package com.noleme.flow.connect.jdbc.module;

import com.noleme.flow.connect.jdbc.JdbcDatabase;
import com.noleme.flow.connect.jdbc.slice.JdbcQueryItems;
import com.noleme.flow.connect.jdbc.slice.JdbcQueryRows;
import com.noleme.flow.connect.jdbc.step.JdbcLookUpItem;
import com.noleme.flow.connect.jdbc.step.JdbcWriteItem;
import com.noleme.flow.connect.jdbc.step.JdbcWriteItems;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * SQL databases: those whose driver is in this application.
 */
public record JdbcModule() implements FlowModule<DataSource>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "jdbc");
    }

    @Override
    public String description()
    {
        return "Queries and updates SQL databases: SQLite and PostgreSQL.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M20 6c0 1.7-3.6 3-8 3S4 7.7 4 6s3.6-3 8-3 8 1.3 8 3zM4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3"));
    }

    @Override
    public Class<DataSource> needs()
    {
        return DataSource.class;
    }

    @Override
    public Optional<ConnectionType<DataSource, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("A SQL database: SQLite or PostgreSQL", JdbcDatabase.class, JdbcDatabase::open));
    }

    @Override
    public List<NodeType<DataSource, ?>> types()
    {
        return List.of(
            NodeType.of("query", "Streams the rows of a query, without loading them all", JdbcQueryRows.class),
            NodeType.of("query-each", "Runs a query for each item, and streams its rows", JdbcQueryItems.class),
            NodeType.of("lookup", "Runs a query for an item, and gives its rows as a list", JdbcLookUpItem.class),
            NodeType.of("write", "Runs a statement for each item, all in one transaction, and gives the number of items", JdbcWriteItems.class),
            NodeType.of("write-each", "Runs a statement for each item, each in its own transaction, and passes the item on", JdbcWriteItem.class)
        );
    }
}
