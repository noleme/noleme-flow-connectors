package com.noleme.flow.connect.jdbc;

import com.noleme.flow.actor.generator.Next;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NamedSqlTest
{
    @Test
    void aStatementNamesItsParameters()
    {
        assertEquals(new NamedSql("insert into a values (?, ?, ?)", List.of("id", "at", "id")), NamedSql.of("insert into a values (:id, :at, :id)"));
        assertEquals(new NamedSql("select ?::date, ':not \\ $1', \":nor\" from a", List.of("day")), NamedSql.of("select :day::date, ':not \\ $1', \":nor\" from a"));
        assertEquals(new NamedSql("select 1 -- it's :not\n, ? /* nor\n:this */", List.of("day")), NamedSql.of("select 1 -- it's :not\n, :day /* nor\n:this */"));
    }

    @Test
    void theFieldsOfAnItemAreWritten(@TempDir Path dir) throws Exception
    {
        var database = new Database(dir.resolve("db"), "create table orders (id text primary key, customer text, amount integer)");
        var insert = NamedSql.of("insert into orders values (:id, :customer, :amount)");
        var ada = new LinkedHashMap<String, Object>();
        ada.put("id", "a");
        ada.put("customer", null);
        ada.put("amount", 5);
        FlowJdbc.<Map<String, Object>, List<Map<String, Object>>>writeAll(database.source(), insert.sql(), insert.binding(Function.identity())).load(List.of(ada));

        try (var connection = database.source().getConnection(); var rows = FlowJdbc.query("select id, customer as who, amount from orders").transform(connection)) {
            var row = (Next.Item<Map<String, Object>>) FlowJdbc.rows(FlowJdbc::asMap).transform(rows).next();
            assertEquals("{id=a, who=null, amount=5}", row.value().toString());
        }

        ada.remove("customer");
        var missing = assertThrows(IllegalArgumentException.class, () -> FlowJdbc.<Map<String, Object>, List<Map<String, Object>>>writeAll(database.source(), insert.sql(), insert.binding(Function.identity())).load(List.of(ada)));
        assertEquals("there is no customer, only [id, amount]", missing.getMessage());
    }
}
