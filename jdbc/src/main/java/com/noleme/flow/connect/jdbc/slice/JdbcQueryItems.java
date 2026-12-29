package com.noleme.flow.connect.jdbc.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.jdbc.NamedSql;
import com.noleme.flow.connect.module.settings.InputsOf;
import com.noleme.flow.slice.Slice;

import java.util.Map;
import javax.sql.DataSource;

/**
 * {@link JdbcQueryEach}, for items of any type: the query names their fields, as in {@code where id = :id}, and a row is a map.
 */
public final class JdbcQueryItems<I> extends Slice<FlowOut<I>, FlowOut<Map<String, Object>>>
{
    private final DataSource database;
    private final NamedSql sql;

    public JdbcQueryItems(DataSource database, String sql)
    {
        this(database, sql, Map.of());
    }

    /** @param inputs what the SQL names as {@code ${key}} */
    @JsonCreator
    public JdbcQueryItems(
        DataSource database,
        @JsonPropertyDescription("The SQL to run for each item. Use `:name` for one of its fields, or `:value` for an item without fields") String sql,
        @InputsOf("sql") Map<String, Object> inputs
    )
    {
        super("query items");
        this.database = database;
        this.sql = NamedSql.of(sql, inputs);
    }

    @Override
    protected FlowOut<Map<String, Object>> define(FlowOut<I> items)
    {
        return items.pipe(new JdbcQueryEach<>(this.database, this.sql.sql(), this.sql.binding(), FlowJdbc::asMap));
    }
}
