package com.noleme.flow.connect.jdbc;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.connect.jdbc.module.JdbcModule;
import com.noleme.flow.connect.jdbc.slice.JdbcQueryItems;
import com.noleme.flow.connect.jdbc.slice.JdbcQueryRows;
import com.noleme.flow.connect.jdbc.step.JdbcLookUpItem;
import com.noleme.flow.connect.jdbc.step.JdbcWriteItems;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.secret.SecretResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JdbcDatabaseTest
{
    private static final SecretResolver NO_SECRETS = _ -> Optional.empty();

    @Test
    void theStepsWorkOnWhatItOpens(@TempDir Path directory) throws Exception
    {
        DataSource opened;
        try (var shop = of("jdbc:sqlite:" + directory.resolve("shop.db")).open(NO_SECRETS)) {
            opened = shop;
            try (var connection = shop.getConnection(); var statement = connection.createStatement()) {
                statement.execute("create table orders (id integer, customer text)");
            }
            var written = Flow.from(() -> List.<Map<String, Object>>of(Map.of("id", 1, "customer", "ada"), Map.of("id", 2, "customer", "bob")).iterator())
                .stream(left -> () -> left.hasNext() ? Next.item(left.next()) : Next.end())
                .accumulate(new JdbcWriteItems<>(shop, "insert into orders values (:id, :customer)"))
                .collect();
            assertEquals(2, Flow.createPipeline(written).run().get(written));

            var rows = Flow.from(new JdbcQueryRows(shop, "select customer from orders order by id"));
            var all = rows.accumulate().collect();
            var again = rows.pipe(new JdbcQueryItems<>(shop, "select id from orders where customer = :customer")).accumulate().accumulate().collect();
            var found = Flow.from(() -> "bob").pipe(new JdbcLookUpItem<>(shop, "select id from orders where customer = :value")).collect();
            var output = Flow.createPipeline(all, again, found).run();
            assertEquals("[{customer=ada}, {customer=bob}]", output.get(all).toString());
            assertEquals("[[{id=1}], [{id=2}]]", output.get(again).toString());
            assertEquals("[{id=2}]", output.get(found).toString());
        }
        assertThrows(SQLException.class, opened::getConnection);
    }

    /* However it is written, and whoever gives it: no text of a run is a part of the SQL */
    @Test
    void whatARunIsGivenIsAValueOfTheSql(@TempDir Path directory) throws Exception
    {
        var database = new Database(directory.resolve("shop.db"), "create table orders (id integer, customer text)", "insert into orders values (1, 'ada'), (2, 'bob'), (3, 'it''s')");
        var steps = """
            steps:
              who:    { type: flow.input-string, config: { key: who, default: ada } }
              most:   { type: flow.input-number, config: { key: most, default: 10 } }
              ids:    { type: flow.input-list, config: { key: ids, of: JSON, default: [1, 2, 3] } }
              read:   { type: jdbc.query, config: { sql: "select id from orders where customer = '${who}' and id in (${ids}) and length(${now.time}) = 8 limit ${most}" } }
              again:  { type: jdbc.query-each, in: read, config: { sql: "select customer from orders where id = :id and customer <> ${who} || 'x'" } }
              found:  { type: jdbc.lookup, in: who, config: { sql: "select id from orders where customer = :value or id = ${most}" } }
              read-all: { type: flow.all, in: read }
              kept:   { type: flow.collect, in: read-all, config: { name: ids } }
              named:  { type: flow.all, in: again }
              names:  { type: flow.collect-all, in: named, config: { name: names } }
              others: { type: flow.collect, in: found, config: { name: others } }
            """;
        var types = new FlowTypes(List.of(new JdbcModule()));
        assertEquals("[{id=1}] [[{customer=ada}]] [{id=1}]", this.run(types, database, steps, Map.of()));
        assertEquals("[{id=3}] [[{customer=it's}]] [{id=2}, {id=3}]", this.run(types, database, steps, Map.of("who", "it's", "most", "2")));
        assertEquals("[] [] []", this.run(types, database, steps, Map.of("who", "' or '1' = '1")));
        assertEquals("[] [] []", this.run(types, database, steps, Map.of("who", "${most}'); drop table orders; --")));
        assertEquals(List.of("3"), database.read("select count(*) from orders"));

        /* The one that uses it gives it a value, or another text of its own */
        var others = types.with(Map.of("orders", FlowDefinition.ofYaml(steps)));
        assertEquals("[{id=1}] [[{customer=ada}]] []", this.run(others, database, """
            steps:
              name: { type: flow.input-string, config: { key: name, default: "' or 1 = 1 --" } }
              who:  { type: flow.input-string, config: { key: who, default: ada } }
              used:
                type: flows.orders
                config: { who: "${name}", most: 5 }
                inside: { read: { config: { sql: "select id from orders where customer = ${who}" } } }
              a: { type: flow.collect, in: used.ids, config: { name: ids } }
              b: { type: flow.collect, in: used.names, config: { name: names } }
              c: { type: flow.collect, in: used.others, config: { name: others } }
            """, Map.of()));
    }

    @Test
    void whatIsWrongWithTheInputsOfTheSqlIsTold() throws Exception
    {
        assertEquals(List.of(
            "none sql: has ${nope}, and there is no input or variable of that name. To write this text as it is, use $${nope}",
            "in-a-name: has ${table} in \"${table}\": an input is a value, and can't be a part of a name",
            "hidden inputs of sql: isn't one of the settings",
            "hidden inputs: isn't one of the settings",
            "of-an-item: has :id, which is a field of an item, and there is no item here. An input is written ${id}"
        ), problems("""
            steps:
              table:     { type: flow.input-string, config: { key: table, default: orders } }
              in-a-name: { type: jdbc.query, config: { sql: 'select * from "${table}"' } }
              hidden:    { type: jdbc.query, config: { sql: 'select 1', inputs of sql: { table: a }, inputs: { table: a } } }
              none:      { type: jdbc.query, config: { sql: 'select ${nope}' } }
              of-an-item: { type: jdbc.query, config: { sql: 'select :id' } }
            """));
    }

    private static List<String> problems(String yaml) throws Exception
    {
        return new FlowTypes(List.of(new JdbcModule())).check(FlowDefinition.ofYaml(yaml)).problems().stream().map(Object::toString).toList();
    }

    private String run(FlowTypes types, Database database, String yaml, Map<String, String> inputs) throws Exception
    {
        var checked = types.check(FlowDefinition.ofYaml(yaml));
        assertEquals(List.of(), checked.problems());
        var flow = checked.forRun(inputs);
        var output = Flow.createPipeline(flow.build(new JdbcModule().with(database.source()))).run(flow.input());
        return output.get("ids") + " " + output.get("names") + " " + output.get("others");
    }

    /* What is wrong is told without its settings, which may have a password in them */
    @Test
    void anAddressThatNoDriverTakesIsRefused()
    {
        var refused = assertThrows(IllegalArgumentException.class, () -> of("jdbc:other://shop?password=none").open(NO_SECRETS));
        assertEquals("no driver here takes jdbc:other://shop", refused.getMessage());
    }

    private static JdbcDatabase of(String url)
    {
        return new JdbcDatabase(url, Optional.empty(), Optional.empty(), 2, Duration.ofSeconds(5), Optional.empty());
    }
}
