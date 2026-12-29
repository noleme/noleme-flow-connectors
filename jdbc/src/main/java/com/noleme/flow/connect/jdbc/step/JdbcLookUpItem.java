package com.noleme.flow.connect.jdbc.step;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.jdbc.NamedSql;
import com.noleme.flow.connect.module.settings.InputsOf;

import java.util.Collection;
import java.util.Map;
import javax.sql.DataSource;

/**
 * Runs a query for an item, and gives its rows as a list. The query names the fields of the item, as in {@code where id = :id}.
 */
public final class JdbcLookUpItem<I> implements Transformer<I, Collection<Map<String, Object>>>
{
    private final DataSource database;
    private final NamedSql sql;

    public JdbcLookUpItem(DataSource database, String sql)
    {
        this(database, sql, Map.of());
    }

    /** @param inputs what the SQL names as {@code ${key}} */
    @JsonCreator
    public JdbcLookUpItem(
        DataSource database,
        @JsonPropertyDescription("The SQL to run for each item. Use `:name` for one of its fields, or `:value` for an item without fields") String sql,
        @InputsOf("sql") Map<String, Object> inputs
    )
    {
        this.database = database;
        this.sql = NamedSql.of(sql, inputs);
    }

    @Override
    public Collection<Map<String, Object>> transform(I item) throws Exception
    {
        return FlowJdbc.lookup(this.database, this.sql.sql(), this.sql.<I>binding(), FlowJdbc::asMap).transform(item);
    }
}
