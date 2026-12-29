package com.noleme.flow.connect.jdbc;

import com.noleme.flow.connect.module.item.Items;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A statement whose parameters have names. In {@code insert into orders values (:id, :amount, ${day})}, {@code :id} is a field of the item
 * that it is run for, and {@code ${day}} is an input, which is the same for all of them.
 * <p>
 * Both are values, whatever is in them: neither can change what the statement does, nor be the name of a table.
 *
 * @param sql for JDBC, with a {@code ?} in place of each name
 * @param parameters what each {@code ?} stands for, in their order. One that is used twice is there twice
 */
public record NamedSql(String sql, List<Parameter> parameters)
{
    /* What is between quotes or in a comment isn't a field, nor is a cast of PostgreSQL */
    private static final Pattern PART = Pattern.compile(
        "(?:\\b(?<type>date|time|timestamp|timestamptz|interval)\\s*)?'(?<text>(?:[^']++|'')*+)'"
            + "|\"[^\"]*\"|--[^\\n]*|/\\*[\\s\\S]*?\\*/|::|(?<escape>\\$\\$\\{)|\\$\\{(?<input>[^{}]*)}|:(?<field>[A-Za-z_]\\w*)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern INPUT = Pattern.compile("\\$\\$\\{|\\$\\{([^{}]*)}");

    public sealed interface Parameter
    {
        /** What an item has under a name. */
        record Field(String name) implements Parameter {}

        /** @param value as a driver takes it */
        record Input(Object value) implements Parameter {}
    }

    public NamedSql
    {
        parameters = List.copyOf(parameters);
    }

    public static NamedSql of(String written)
    {
        return of(written, Map.of());
    }

    /**
     * An input can be alone, as in {@code day = ${day}}, or in a text, as in {@code name like '%${name}%'}. One that is a list is several
     * values, as in {@code id in (${ids})}. {@code $${day}} is that text, without a dollar.
     *
     * @param inputs by key. A key that isn't there stays as it is written
     * @throws IllegalArgumentException if an input is where SQL takes no value
     */
    public static NamedSql of(String written, Map<String, Object> inputs)
    {
        var parameters = new ArrayList<Parameter>();
        var sql = PART.matcher(written).replaceAll(part -> Matcher.quoteReplacement(replace(part, inputs, parameters)));
        if (sql.strip().equals("?"))
            throw new IllegalArgumentException("is only " + written.strip() + ": an input is a value of the SQL, and can't be all of it");
        return new NamedSql(sql, parameters);
    }

    private static String replace(MatchResult part, Map<String, Object> inputs, List<Parameter> parameters)
    {
        if (part.group("escape") != null)
            return "${";
        if (part.group("field") != null)
        {
            parameters.add(new Parameter.Field(part.group("field")));
            return "?";
        }
        if (part.group("input") != null)
            return inputs.containsKey(part.group("input").strip()) ? values(part.group("input").strip(), inputs, parameters) : part.group();

        var named = INPUT.matcher(part.group()).results().map(found -> found.group(1)).filter(key -> key != null && inputs.containsKey(key.strip())).findFirst();
        if (named.isPresent() && part.group().startsWith("\""))
            throw new IllegalArgumentException("has ${" + named.get() + "} in " + part.group() + ": an input is a value, and can't be a part of a name");
        if (named.isEmpty() || part.group("text") == null)
            return part.group().replace("$${", "${");

        parameters.add(new Parameter.Input(filled(part.group("text").replace("''", "'"), inputs)));
        /* In date '2026-12-25', the type is a part of the text, and not in date ? */
        return part.group("type") == null ? "?" : "cast(? as " + part.group("type") + ")";
    }

    private static String values(String key, Map<String, Object> inputs, List<Parameter> parameters)
    {
        var values = inputs.get(key) instanceof Collection<?> all ? all : List.of(inputs.get(key));
        if (values.isEmpty())
            throw new IllegalArgumentException("has ${" + key + "}, which is an empty list: SQL can't have one");
        values.forEach(value -> parameters.add(new Parameter.Input(bound(value))));
        return values.stream().map(_ -> "?").collect(Collectors.joining(", "));
    }

    private static String filled(String text, Map<String, Object> inputs)
    {
        return INPUT.matcher(text).replaceAll(found -> Matcher.quoteReplacement(found.group(1) == null ? "${"
            : inputs.containsKey(found.group(1).strip()) ? asText(inputs.get(found.group(1).strip()))
            : found.group()));
    }

    /** A whole number is one, as when it's written in the SQL. A database has no class for what is nested. */
    private static Object bound(Object value)
    {
        return switch (value) {
            case BigDecimal number when number.stripTrailingZeros().scale() <= 0 && number.toBigInteger().bitLength() < Integer.SIZE -> number.intValueExact();
            case BigDecimal number when number.stripTrailingZeros().scale() <= 0 && number.toBigInteger().bitLength() < Long.SIZE -> number.longValueExact();
            case Map<?, ?> _, Collection<?> _ -> Items.json(value).toString();
            case null, default -> value;
        };
    }

    private static String asText(Object value)
    {
        return bound(value) instanceof BigDecimal number ? number.toPlainString() : String.valueOf(bound(value));
    }

    /**
     * Gives each parameter its value, whatever the driver can make of it: that of an item under its name, or the one of an input. A name
     * that the item doesn't have fails, and one that is null doesn't.
     */
    public <I> FlowJdbc.Binding<I> binding(Function<I, Map<String, Object>> fields)
    {
        return (statement, value) -> this.bind(statement, fields.apply(value));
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

    /**
     * For a statement that is run once, rather than for an item.
     *
     * @throws IllegalArgumentException if it names a field
     */
    public FlowJdbc.Parameters withoutItem()
    {
        for (var parameter : this.parameters)
        {
            if (parameter instanceof Parameter.Field(var name))
                throw new IllegalArgumentException("has :" + name + ", which is a field of an item, and there is no item here. An input is written ${" + name + "}");
        }
        return statement -> this.bind(statement, Map.of());
    }

    private void bind(PreparedStatement statement, Map<String, Object> item) throws SQLException
    {
        for (int i = 0; i < this.parameters.size(); i++)
            statement.setObject(i + 1, switch (this.parameters.get(i)) {
                case Parameter.Input(var value) -> value;
                case Parameter.Field(var name) when item.containsKey(name) -> item.get(name);
                case Parameter.Field(var name) -> throw new IllegalArgumentException("there is no " + name + ", only " + item.keySet());
            });
    }
}
