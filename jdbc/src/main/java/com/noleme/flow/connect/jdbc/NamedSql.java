package com.noleme.flow.connect.jdbc;

import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A statement whose parameters have names, as in {@code insert into orders values (:id, :amount)}.
 *
 * @param sql for JDBC, with a {@code ?} in place of each name
 * @param names of the parameters, in the order of the {@code ?}. One that is used twice is there twice
 */
public record NamedSql(String sql, List<String> names)
{
    /* What is between quotes or in a comment isn't a name, nor is a cast of PostgreSQL */
    private static final Pattern NAME = Pattern.compile("'[^']*'|\"[^\"]*\"|--[^\\n]*|/\\*[\\s\\S]*?\\*/|::|:([A-Za-z_]\\w*)");

    public NamedSql
    {
        names = List.copyOf(names);
    }

    public static NamedSql of(String written)
    {
        var names = new ArrayList<String>();
        var sql = NAME.matcher(written).replaceAll(found -> {
            if (found.group(1) == null)
                return Matcher.quoteReplacement(found.group());
            names.add(found.group(1));
            return "?";
        });
        return new NamedSql(sql, names);
    }

    /**
     * Gives each parameter what a value has under its name, whatever the driver can make of it. One that isn't there fails, and one
     * that is null doesn't.
     */
    public <I> FlowJdbc.Binding<I> binding(Function<I, Map<String, Object>> fields)
    {
        return (statement, value) -> {
            var item = fields.apply(value);
            for (int i = 0; i < this.names.size(); i++)
            {
                var name = this.names.get(i);
                if (!item.containsKey(name))
                    throw new IllegalArgumentException("there is no " + name + ", only " + item.keySet());
                statement.setObject(i + 1, item.get(name));
            }
        };
    }

    /** The same with the fields of an item of any type, or {@code :value} for one without fields. */
    public <I> FlowJdbc.Binding<I> binding()
    {
        return this.binding(item -> {
            var values = Items.values(item);
            /* A database has no class for what is nested */
            values.replaceAll((_, value) -> value instanceof JsonNode nested ? nested.toString() : value);
            return values;
        });
    }
}
