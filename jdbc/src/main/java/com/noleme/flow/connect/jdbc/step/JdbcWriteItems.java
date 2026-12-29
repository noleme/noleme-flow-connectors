package com.noleme.flow.connect.jdbc.step;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.jdbc.NamedSql;
import com.noleme.flow.connect.module.settings.InputsOf;

import java.util.Collection;
import java.util.Map;
import javax.sql.DataSource;

/**
 * Runs a statement for each item of a stream, all in one transaction, and gives the number of items.
 */
public final class JdbcWriteItems<I> implements Accumulator<I, Integer>
{
    private final DataSource database;
    private final NamedSql sql;

    public JdbcWriteItems(DataSource database, String sql)
    {
        this(database, sql, Map.of());
    }

    /** @param inputs what the SQL names as {@code ${key}} */
    @JsonCreator
    public JdbcWriteItems(
        DataSource database,
        @JsonPropertyDescription("The SQL to run for each item. Use `:name` for one of its fields, or `:value` for an item without fields") String sql,
        @InputsOf("sql") Map<String, Object> inputs
    )
    {
        this.database = database;
        this.sql = NamedSql.of(sql, inputs);
    }

    @Override
    public Integer accumulate(Collection<I> items) throws Exception
    {
        FlowJdbc.<I, Collection<I>>writeAll(this.database, this.sql.sql(), this.sql.binding()).load(items);
        return items.size();
    }
}
