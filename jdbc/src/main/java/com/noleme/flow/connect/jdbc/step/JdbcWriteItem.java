package com.noleme.flow.connect.jdbc.step;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.jdbc.NamedSql;
import com.noleme.flow.connect.module.settings.InputsOf;

import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

/**
 * Runs a statement for an item, in its own transaction, and passes the item on.
 */
public final class JdbcWriteItem<I> implements Transformer<I, I>
{
    private final DataSource database;
    private final NamedSql sql;

    public JdbcWriteItem(DataSource database, String sql)
    {
        this(database, sql, Map.of());
    }

    /** @param inputs what the SQL names as {@code ${key}} */
    @JsonCreator
    public JdbcWriteItem(
        DataSource database,
        @JsonPropertyDescription("The SQL to run for each item. Use `:name` for one of its fields, or `:value` for an item without fields") String sql,
        @InputsOf("sql") Map<String, Object> inputs
    )
    {
        this.database = database;
        this.sql = NamedSql.of(sql, inputs);
    }

    @Override
    public I transform(I item) throws Exception
    {
        FlowJdbc.<I, List<I>>writeAll(this.database, this.sql.sql(), this.sql.binding()).load(List.of(item));
        return item;
    }
}
