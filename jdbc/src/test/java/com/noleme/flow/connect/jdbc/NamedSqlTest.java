package com.noleme.flow.connect.jdbc;

import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.connect.jdbc.NamedSql.Parameter;
import com.noleme.flow.connect.jdbc.NamedSql.Parameter.Field;
import com.noleme.flow.connect.jdbc.NamedSql.Parameter.Input;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NamedSqlTest
{
    @Test
    void aStatementNamesItsParameters()
    {
        assertEquals(new NamedSql("insert into a values (?, ?, ?)", fields("id", "at", "id")), NamedSql.of("insert into a values (:id, :at, :id)"));
        assertEquals(new NamedSql("select ?::date, ':not \\ $1', \":nor\" from a", fields("day")), NamedSql.of("select :day::date, ':not \\ $1', \":nor\" from a"));
        assertEquals(new NamedSql("select 1 -- it's :not\n, ? /* nor\n:this */", fields("day")), NamedSql.of("select 1 -- it's :not\n, :day /* nor\n:this */"));
    }

    @Test
    void anInputIsAValue()
    {
        var inputs = Map.<String, Object>of("day", LocalDate.parse("2026-12-25"), "many", new BigDecimal("12.0"), "price", new BigDecimal("2.50"), "far", new BigDecimal("3000000000"), "name", "it's", "ids", List.of("a", "b"), "order", Map.of("id", 1));
        assertEquals(new NamedSql("select * from a where day = ? and id = ? limit ?", List.of(new Input(LocalDate.parse("2026-12-25")), new Field("id"), new Input(12))), NamedSql.of("select * from a where day = ${day} and id = :id limit ${ many }", inputs));
        assertEquals(List.of(new Input(new BigDecimal("2.50")), new Input(3_000_000_000L), new Input("{\"id\":1}")), NamedSql.of("values (${price}, ${far}, ${order})", inputs).parameters());
        assertEquals(new NamedSql("select * from a where id in (?, ?)", List.of(new Input("a"), new Input("b"))), NamedSql.of("select * from a where id in (${ids})", inputs));

        /* As someone writes it who thinks of it as text: the quotes go, since the value isn't between any */
        assertEquals(new NamedSql("select * from a where name like ? or name = ?", List.of(new Input("%it's%"), new Input("a 'b' it's 12 2.50 ${x}"))), NamedSql.of("select * from a where name like '%${name}%' or name = 'a ''b'' ${name} ${many} ${price} $${x}'", inputs));
        assertEquals(new NamedSql("select cast(? as DATE) + cast(? as interval), ?::date, date '2026-12-25'", List.of(new Input("2026-12-25"), new Input("12 days"), new Input("2026-12-25"))), NamedSql.of("select DATE '${day}' + interval '${many} days', '${day}'::date, date '2026-12-25'", inputs));

        /* What isn't an input stays as it is */
        assertEquals(new NamedSql("select '${x}', ${x}, ${day} -- ${day}\n, 'day'", List.of()), NamedSql.of("select '${x}', ${x}, $${day} -- ${day}\n, 'day'", inputs));
    }

    @Test
    void anInputCantBeAnythingElse()
    {
        var inputs = Map.<String, Object>of("table", "orders", "ids", List.of());
        assertRefused("has ${table} in \"${table}\": an input is a value, and can't be a part of a name", "select * from \"${table}\"", inputs);
        assertRefused("is only ${table}: an input is a value of the SQL, and can't be all of it", "${table}", inputs);
        assertRefused("has ${ids}, which is an empty list: SQL can't have one", "select * from a where id in (${ids})", inputs);
        assertEquals("has :id, which is a field of an item, and there is no item here. An input is written ${id}", assertThrows(IllegalArgumentException.class, NamedSql.of("select * from a where id = :id")::withoutItem).getMessage());
    }

    private static void assertRefused(String why, String sql, Map<String, Object> inputs)
    {
        assertEquals(why, assertThrows(IllegalArgumentException.class, () -> NamedSql.of(sql, inputs)).getMessage());
    }

    private static List<Parameter> fields(String... names)
    {
        return Stream.of(names).<Parameter>map(Field::new).toList();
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
