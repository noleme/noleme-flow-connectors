package com.noleme.flow.connect.jdbc.slice;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.slice.Slice;

import java.util.Map;
import javax.sql.DataSource;

/**
 * Streams the rows of a query, without loading them all.
 */
public final class JdbcQueryRows extends Slice<Void, FlowOut<Map<String, Object>>>
{
    private final DataSource database;
    private final String sql;

    public JdbcQueryRows(
        DataSource database,
        @JsonPropertyDescription("The SQL to run, with the rights of the connection's user") String sql
    )
    {
        super("query rows");
        this.database = database;
        this.sql = sql;
    }

    @Override
    protected FlowOut<Map<String, Object>> define(Void none)
    {
        return Flow.open(this.database::getConnection).name("connection")
            .open(FlowJdbc.query(this.sql)).name("run")
            .stream(FlowJdbc.rows(FlowJdbc::asMap))
        ;
    }
}
