package com.noleme.flow.connect.jdbc.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.jdbc.NamedSql;
import com.noleme.flow.connect.module.settings.InputsOf;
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
    private final FlowJdbc.Parameters parameters;

    public JdbcQueryRows(DataSource database, String sql)
    {
        this(database, sql, Map.of());
    }

    /** @param inputs what the SQL names as {@code ${key}} */
    @JsonCreator
    public JdbcQueryRows(
        DataSource database,
        @JsonPropertyDescription("The SQL to run, with the rights of the connection's user. An input such as `${day}` is always a value") String sql,
        @InputsOf("sql") Map<String, Object> inputs
    )
    {
        super("query rows");
        this.database = database;
        var named = NamedSql.of(sql, inputs);
        this.sql = named.sql();
        this.parameters = named.withoutItem();
    }

    @Override
    protected FlowOut<Map<String, Object>> define(Void none)
    {
        return Flow.open(this.database::getConnection).name("connection")
            .open(FlowJdbc.query(this.sql, this.parameters)).name("run")
            .stream(FlowJdbc.rows(FlowJdbc::asMap))
        ;
    }
}
