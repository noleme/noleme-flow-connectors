package com.noleme.flow.connect.jdbc.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.slice.Slice;

import java.sql.Connection;
import javax.sql.DataSource;

/**
 * Runs a query for each item, and streams its rows as they are read. Each has a connection of its own, which is closed after the
 * last row.
 */
public final class JdbcQueryEach<I, O> extends Slice<FlowOut<I>, FlowOut<O>>
{
    private final DataSource database;
    private final String sql;
    private final FlowJdbc.Binding<I> binding;
    private final FlowJdbc.Row<O> row;

    public JdbcQueryEach(DataSource database, String sql, FlowJdbc.Binding<I> binding, FlowJdbc.Row<O> row)
    {
        super("query each");
        this.database = database;
        this.sql = sql;
        this.binding = binding;
        this.row = row;
    }

    @Override
    protected FlowOut<O> define(FlowOut<I> items)
    {
        return items
            .join(items.open(_ -> this.database.getConnection()), Asked<I>::new)
            .open(asked -> FlowJdbc.query(this.sql, statement -> this.binding.bind(statement, asked.value())).transform(asked.connection()))
            .stream(FlowJdbc.rows(this.row))
        ;
    }

    private record Asked<I>(I value, Connection connection) {}
}
