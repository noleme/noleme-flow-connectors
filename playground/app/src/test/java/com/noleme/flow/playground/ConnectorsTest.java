package com.noleme.flow.playground;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.io.output.Output;
import com.noleme.flow.playground.engine.activation.outcome.Values;
import com.noleme.flow.playground.engine.activation.value.ValueStore.Room;
import com.noleme.flow.playground.sample.SampleWorld;
import com.sun.net.httpserver.HttpServer;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The steps of each module, in flows that run in the sample world. */
class ConnectorsTest
{
    private static final Room ROOM = new Room(200, 20, 1_000_000);
    private SampleWorld world;
    private FlowTypes types;
    private Path folder;

    @BeforeEach
    void open() throws Exception
    {
        this.world = new SampleWorld();
        this.types = new FlowTypes(this.world.in(FlowModule.all()));
        this.folder = Path.of(this.world.connections().get("folder").config().get("path").asString());
    }

    @AfterEach
    void close() throws Exception
    {
        this.world.close();
    }

    @Test
    void filesAreReadAndWritten() throws Exception
    {
        this.run("""
            steps:
              sales: { type: files.open, config: { glob: "sales/*.csv", atOnce: 2 } }
              copies: { type: files.save, in: [sales.name, sales.content], config: { into: copies } }
              name: { type: flow.text, config: { text: sales/shop1.csv } }
              shop: { type: files.read, in: name }
              lines: { type: commons.lines, in: shop }
              to: { type: flow.text, config: { text: lines/shop1.txt.gz } }
              written: { type: files.write-lines, in: [lines, to], config: { gzip: true } }
            """);

        assertEquals(Files.readString(this.folder.resolve("sales/shop2.csv")), Files.readString(this.folder.resolve("copies/sales/shop2.csv")));
        assertEquals(31L, this.value("""
            steps:
              name: { type: flow.text, config: { text: lines/shop1.txt.gz } }
              file: { type: files.read, in: name }
              text: { type: commons.gunzip, in: file }
              lines: { type: commons.lines, in: text }
              result: { type: flow.count, in: lines }
            """).longValue());
    }

    @Test
    void aStepCannotLeaveTheFolderOfItsConnection() throws Exception
    {
        var outside = Files.createTempFile("outside-", ".txt");
        for (var name : List.of("../" + outside.getFileName(), outside.toString()))
        {
            var refusal = assertThrows(RunException.class, () -> this.run("""
                steps:
                  name: { type: flow.text, config: { text: "%s" } }
                  text: { type: flow.text, config: { text: hello } }
                  bytes: { type: commons.to-json, in: text }
                  file: { type: files.write, in: [bytes, name] }
                """.formatted(name)));
            assertTrue(refusal.getMessage().contains("file"), refusal.getMessage());
        }
        assertEquals("", Files.readString(outside));
        Files.delete(outside);
        assertThrows(InvalidFlow.class, () -> this.run("""
            steps:
              sales: { type: files.open }
              copies: { type: files.save, in: [sales.name, sales.content], config: { into: ../elsewhere } }
            """));
    }

    @Test
    void tablesawAddsUpSeveralFiles() throws Exception
    {
        var steps = """
            steps:
              sales: { type: files.open, config: { glob: "sales/*.csv" } }
              table:
                type: tablesaw.one-table
                in: [sales.name, sales.content]
                config: { csv: { columns: [{ name: customer }, { name: quantity, type: INTEGER }] } }
              totals: { type: tablesaw.summarize, in: table, config: { by: [customer], of: [quantity], functions: [SUM, COUNT] } }
              result: { type: tablesaw.sort, in: totals, config: { by: ["-Sum [quantity]", customer] } }
              rows: { type: tablesaw.rows, in: result }
              all: { type: flow.all, in: rows }
              every: { type: flow.collect, in: all, config: { name: rows } }
              bytes: { type: tablesaw.write-csv, in: result }
              csv: { type: flow.collect, in: bytes, config: { name: csv } }
            """;
        var output = this.run(steps + "  out: { type: flow.collect, in: result, config: { name: result } }\n");

        var table = Values.kept("result", output.get("result"), ROOM);
        assertEquals(6, table.seen());
        assertEquals(Values.kept("rows", output.get("rows"), ROOM).value(), table.value());
        assertTrue(new String((byte[]) output.get("csv"), StandardCharsets.UTF_8).startsWith("customer,Sum [quantity],Count [quantity]"));
        double before = Double.MAX_VALUE;
        for (var row : table.value())
        {
            assertTrue(row.get("Sum [quantity]").asDouble() <= before, row.toString());
            before = row.get("Sum [quantity]").asDouble();
        }
    }

    @Test
    void dflibFiltersGroupsAndJoins() throws Exception
    {
        this.zip("sales", "partner.zip");
        var rows = this.value("""
            steps:
              name: { type: flow.text, config: { text: partner.zip } }
              zip: { type: files.read, in: name }
              files: { type: archive.unzip, in: zip }
              sales: { type: dflib.one-table, in: [files.name, files.content], config: { csv: { columns: [{ name: quantity, type: INTEGER }, { name: day, type: DATE }] } } }
              checked: { type: dflib.require-columns, in: sales, config: { columns: [sku, quantity, day] } }
              christmas: { type: dflib.where, in: checked, config: { condition: "date(day) = '2026-12-25' and long(quantity) > 1" } }
              totals: { type: dflib.aggregate, in: christmas, config: { by: [sku], values: "sku, count() as sales, sum(long(quantity)) as sold" } }
              products: { type: jdbc.query, config: { sql: "select sku, name, price from products" } }
              all: { type: flow.all, in: products }
              catalogue: { type: dflib.table, in: all }
              both: { type: dflib.join, in: [totals, catalogue], config: { on: [sku], how: FULL } }
              amounts: { type: dflib.select, in: both, config: { columns: "sku, name, long(price) * long(sold) as amount" } }
              result: { type: dflib.sort, in: amounts, config: { by: sku } }
            """);

        assertEquals(10, rows.size());
        assertEquals(List.of("sku", "name", "amount"), List.copyOf(rows.get(0).propertyNames()));
        assertEquals("SKU-100", rows.get(0).get("sku").asString());
        assertEquals("Hammer", rows.get(0).get("name").asString());
    }

    /* The editor tells, before anything runs */
    @Test
    void whatIsWrittenWrongIsToldByTheCheck()
    {
        var problems = this.types.check(FlowDefinition.ofYaml("""
            steps:
              name: { type: flow.text, config: { text: sales/shop1.csv } }
              file: { type: files.read, in: name }
              table: { type: dflib.read-csv, in: file, config: { separator: ";;" } }
              where: { type: dflib.where, in: table, config: { condition: "amount >" } }
              select: { type: dflib.select, in: table, config: { columns: "sku as" } }
              join: { type: flow.join, in: [name, name], config: { how: CONCATENATE } }
            """).within(this.world.connections())).problems();

        assertEquals(List.of("table", "where", "select", "join", "join"), problems.stream().map(problem -> problem.step().orElseThrow()).toList(), problems.toString());
        assertTrue(problems.get(1).message().contains("line 1:"), problems.toString());
        assertTrue(problems.getLast().message().contains("Collection"), problems.toString());
    }

    @Test
    void anItemOfAStreamTakesWhatAListHas() throws Exception
    {
        var rows = this.value("""
            steps:
              products: { type: jdbc.query, config: { sql: "select sku, name from products where sku < 'SKU-105'" } }
              catalogue: { type: flow.all, in: products }
              name: { type: flow.text, config: { text: sales/shop1.csv } }
              file: { type: files.read, in: name }
              table: { type: tablesaw.read-csv, in: file }
              sales: { type: tablesaw.rows, in: table }
              named: { type: flow.enrich, in: [sales, catalogue], config: { on: sku, unmatched: LEAVE_OUT } }
              result: { type: flow.all, in: named }
            """);

        assertFalse(rows.isEmpty());
        for (var row : rows)
            assertTrue(row.get("sku").asString().compareTo("SKU-105") < 0 && row.hasNonNull("name") && row.hasNonNull("customer"), row.toString());
    }

    @Test
    void itemsAreGroupedAndJoinedByTheirTime() throws Exception
    {
        Files.writeString(this.folder.resolve("orders.jsonl"), """
            {"id":"a","at":"2026-12-26T08:00:00Z"}
            {"id":"b","at":"2026-12-26T08:10:00Z"}
            {"id":"c","at":"2026-12-26T09:05:00Z"}
            """);
        Files.writeString(this.folder.resolve("payments.jsonl"), """
            {"order":"b","at":"2026-12-26T08:12:00Z","amount":12.50}
            {"order":"a","at":"2026-12-26T08:14:00Z","amount":7}
            {"order":"c","at":"2026-12-26T11:00:00Z","amount":9}
            """);
        var streams = """
            steps:
              one: { type: flow.text, config: { text: orders.jsonl } }
              one-file: { type: files.read, in: one }
              one-items: { type: commons.json-values, in: one-file }
              orders: { type: flow.timed, in: one-items, config: { field: at } }
              two: { type: flow.text, config: { text: payments.jsonl } }
              two-file: { type: files.read, in: two }
              two-items: { type: commons.json-values, in: two-file }
              payments: { type: flow.timed, in: two-items, config: { field: at } }
            """;

        var paid = this.value(streams + """
              paid: { type: flow.join-streams, in: [orders, payments], config: { on: id, otherOn: order, within: PT30M } }
              result: { type: flow.all, in: paid }
            """);
        assertEquals("""
            [{"id":"a","at":"2026-12-26T08:00:00Z","order":"a","other_at":"2026-12-26T08:14:00Z","amount":7},\
            {"id":"b","at":"2026-12-26T08:10:00Z","order":"b","other_at":"2026-12-26T08:12:00Z","amount":12.50}]""", sorted(paid));

        var all = this.value(streams + """
              paid: { type: flow.join-streams, in: [orders, payments], config: { on: id, otherOn: order, within: PT30M, which: ALL } }
              result: { type: flow.all, in: paid }
            """);
        assertEquals(List.of(1, 1, 0), all.valueStream().sorted((a, b) -> a.get("id").asString().compareTo(b.get("id").asString())).map(order -> order.get("matches").size()).toList());

        var hours = this.value(streams + """
              hours: { type: flow.per-period, in: orders, config: { every: PT1H } }
              hour: { type: flow.pair, in: [hours.start, hours.items], config: { value: hour, other: orders } }
              result: { type: flow.all, in: hour }
              ignored: { type: flow.count, in: payments }
            """);
        assertEquals(List.of("2026-12-26T08:00:00Z 2", "2026-12-26T09:00:00Z 1"), hours.valueStream().map(hour -> hour.get("hour").asString() + " " + hour.get("orders").size()).toList());
    }

    @Test
    void aModuleCanBeTurnedOff() throws Exception
    {
        var settings = Map.of("playground.modules.shop.enabled", "false", "playground.modules.crawl.enabled", "true", "playground.modules.chart.map.tiles", "none");
        var config = new SmallRyeConfigBuilder().withSources(new PropertiesConfigSource(settings, "test", 100)).build();
        var names = new PlaygroundConfig().types(config, Path.of("nowhere"), List.of()).describe().stream().map(module -> module.name()).toList();
        assertFalse(names.contains("shop"), names.toString());
        assertTrue(names.containsAll(List.of("crawl", "chart", "flow", "s3")), names.toString());
    }

    @Test
    void theShopBillsAndShipsItsOrders() throws Exception
    {
        var orders = """
            steps:
              lines: { type: flow.list, config: { items: [
                { id: a, customer: ada, amount: 12000, currency: EUR, at: "2026-12-26T08:00:00Z" },
                { id: b, customer: bob, amount: 2400, currency: EUR, at: "2026-12-26T08:00:00Z" },
                { id: f, customer: farid, amount: 24000, currency: EUR, at: "2026-12-26T08:00:00Z" }
              ] } }
              each: { type: flow.each, in: lines }
              json: { type: commons.to-json, in: each }
              orders: { type: shop.parse-order, in: json }
            """;

        var invoices = this.value(orders + """
              customers: { type: shop.customers }
              lowered: { type: shop.discount, in: [orders, customers] }
              invoices: { type: shop.invoice, in: lowered, config: { days: 10 } }
              result: { type: flow.all, in: invoices }
            """);
        assertEquals(List.of("ada 9000 + 1800 = 10800", "bob 2000 + 400 = 2400", "farid 19000 + 3800 = 22800"), invoices.valueStream().map(one -> one.get("customer").asString() + " " + one.get("net") + " + " + one.get("vat") + " = " + one.get("total")).sorted().toList());
        assertEquals("2027-01-05", invoices.get(0).get("due").asString());

        /* No courier goes to farid, whatever the amount is */
        var shipped = this.value(orders + """
              carrier: { type: shop.choose-carrier, in: orders }
              fast: { type: shop.ship, in: carrier.courier, config: { by: COURIER } }
              slow: { type: shop.ship, in: carrier.post, config: { by: POST } }
              fast-ones: { type: flow.all, in: fast }
              slow-ones: { type: flow.all, in: slow }
              result: { type: flow.pair, in: [fast-ones, slow-ones], config: { value: fast, other: slow } }
            """);
        assertEquals(List.of("ada 2026-12-27"), shipped.get("fast").valueStream().map(one -> one.get("customer").asString() + " " + one.get("arrives").asString()).toList());
        assertEquals(List.of("bob 2026-12-30", "farid 2026-12-30"), shipped.get("slow").valueStream().map(one -> one.get("customer").asString() + " " + one.get("arrives").asString()).sorted().toList());
    }

    @Test
    void objectsAreSavedMovedAndDeleted() throws Exception
    {
        var written = this.value("""
            steps:
              sales: { type: files.open, config: { glob: "sales/*.csv" } }
              saved: { type: s3.save-all, connection: store, in: [sales.name, sales.content], config: { bucket: lake, prefix: "in/" } }
              moved: { type: s3.move, connection: store, in: saved, config: { bucket: lake, prefix: "done/" } }
              result: { type: flow.all, in: moved }
            """);
        assertEquals(List.of("done/in/sales/shop1.csv", "done/in/sales/shop2.csv", "done/in/sales/shop3.csv"), written.valueStream().map(object -> object.get("key").asString()).sorted().toList());

        this.run("""
            steps:
              text: { type: flow.text, config: { text: first } }
              bytes: { type: commons.to-json, in: text }
              to: { type: s3.at, config: { bucket: lake, key: done/in/sales/shop1.csv } }
              kept: { type: s3.write, connection: store, in: [bytes, to], config: { ifAbsent: true } }
              from: { type: s3.at, config: { bucket: lake, key: done/in/sales/shop2.csv } }
              copy: { type: s3.at, config: { bucket: lake, key: copy.csv } }
              copied: { type: s3.copy, connection: store, in: [from, copy] }
              gone: { type: s3.at, config: { bucket: lake, key: done/in/sales/shop3.csv } }
              deleted: { type: s3.delete, connection: store, in: gone }
              products: { type: jdbc.query, config: { sql: "select sku, price from products" } }
              lines-to: { type: s3.at, config: { bucket: lake, key: products.jsonl } }
              lines: { type: s3.write-lines, connection: store, in: [products, lines-to] }
            """);
        var names = this.value("""
            steps:
              all: { type: s3.at, config: { bucket: lake, key: "" } }
              objects: { type: s3.list, connection: store, in: all }
              result: { type: flow.all, in: objects }
            """);
        assertEquals(List.of("copy.csv", "done/in/sales/shop1.csv", "done/in/sales/shop2.csv", "products.jsonl"), names.valueStream().map(object -> object.get("key").asString()).toList());
        assertEquals(10, this.value("""
            steps:
              at: { type: s3.at, config: { bucket: lake, key: products.jsonl } }
              file: { type: s3.read, connection: store, in: at }
              values: { type: commons.json-values, in: file }
              result: { type: flow.count, in: values }
            """).intValue());
        assertTrue(this.value("""
            steps:
              at: { type: s3.at, config: { bucket: lake, key: done/in/sales/shop1.csv } }
              file: { type: s3.read, connection: store, in: at }
              lines: { type: commons.lines, in: file }
              result: { type: flow.all, in: lines }
            """).get(0).asString().startsWith("day,customer"));
    }

    @Test
    void whatIsSentToATopicCanBeRead() throws Exception
    {
        assertEquals(10, this.value("""
            steps:
              products: { type: jdbc.query, config: { sql: "select sku, price from products" } }
              result: { type: kafka.send-all, in: products, config: { topic: products, key: sku } }
            """).intValue());
        this.run("""
            steps:
              products: { type: jdbc.query, config: { sql: "select sku, price from products where sku = 'SKU-101'" } }
              sent: { type: kafka.send, in: products, config: { topic: products, key: sku } }
            """);
        assertEquals(11, this.value("""
            steps:
              records: { type: kafka.available, config: { topic: products, group: prices } }
              result: { type: flow.count, in: records }
            """).intValue());

        var refusal = assertThrows(RunException.class, () -> this.run("""
            steps:
              products: { type: jdbc.query, config: { sql: "select sku from products" } }
              sent: { type: kafka.send, in: products, config: { topic: products, key: code } }
            """));
        assertTrue(refusal.getCause().getMessage().contains("no value in the field code"), String.valueOf(refusal.getCause()));
    }

    @Test
    void aTextIsReadAsAFile() throws Exception
    {
        assertEquals("[{\"town\":\"Rennes\",\"note\":\"rain, again\"},{\"town\":\"Nîmes\",\"note\":\"sun\"}]", this.value("""
            steps:
              text: { type: flow.text, config: { text: "town,note\\nRennes,\\"rain, again\\"\\nNîmes,sun\\n" } }
              opened: { type: commons.open-text, in: text }
              table: { type: dflib.read-csv, in: opened }
              rows: { type: dflib.rows, in: table }
              result: { type: flow.all, in: rows }
            """).toString());
    }

    @Test
    void rowsAreLookedUpAndWrittenForEachItem() throws Exception
    {
        var result = this.value("""
            steps:
              skus: { type: jdbc.query, config: { sql: "select sku from products where sku < 'SKU-103'" } }
              sku: { type: flow.field, in: skus, config: { field: sku } }
              found: { type: jdbc.lookup, in: sku, config: { sql: "select name from products where sku = :value" } }
              each: { type: flow.each, in: found }
              more: { type: jdbc.query-each, in: skus, config: { sql: "select name from products where sku > :sku and sku < 'SKU-104'" } }
              raised: { type: jdbc.write-each, in: skus, config: { sql: "update products set price = 1 where sku = :sku" } }
              names: { type: flow.count, in: each }
              all-names: { type: flow.all, in: names }
              others: { type: flow.count, in: more }
              all-others: { type: flow.all, in: others }
              done: { type: flow.all, in: raised }
              both: { type: flow.pair, in: [all-names, all-others] }
              result: { type: flow.pair, in: [both, done], config: { value: counts, other: raised } }
            """);
        assertEquals("[1,1,1]", result.at("/counts/value").toString());
        assertEquals("[3,2,1]", result.at("/counts/other").toString());
        assertEquals("SKU-100", result.at("/raised/0/sku").asString());
        assertEquals(3, this.value("""
            steps:
              rows: { type: jdbc.query, config: { sql: "select sku from products where price = 1" } }
              result: { type: flow.count, in: rows }
            """).intValue());
    }

    /* PostgreSQL checks the types of parameters, unless its URL says stringtype=unspecified */
    @Test
    void anInputIsAValueOfTheSql() throws Exception
    {
        var shop = this.world.connections().get("shop").config().get("url").asString();
        for (var url : List.of(shop, shop.replace("&stringtype=unspecified", "")))
        {
            var result = this.value("""
                connections:
                  database: { type: jdbc, config: { url: "%s" } }
                steps:
                  day: { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
                  days: { type: flow.input-number, config: { key: days, default: 2 } }
                  part: { type: flow.input-string, config: { key: part, default: amm } }
                  skus: { type: flow.input-list, config: { key: skus, default: [SKU-100, SKU-101] } }
                  hostile: { type: flow.input-string, config: { key: hostile, default: "' or 1 = 1 --" } }
                  found:
                    type: jdbc.query
                    connection: database
                    config:
                      sql: >-
                        select sku, ${days} + 1 as more, cast(${day} as text) as day from products
                        where sku in (${skus}) and name like '%%${part}%%'
                        and date '2026-12-25' = ${day} and timestamp '2026-12-27 00:00' = date '${day}' + interval '${days} days'
                        order by sku limit ${days}
                  none: { type: jdbc.query, connection: database, config: { sql: "select sku from products where name = ${hostile} or name = '${hostile}'" } }
                  rows: { type: flow.all, in: found }
                  count: { type: flow.count, in: none }
                  result: { type: flow.pair, in: [rows, count] }
                """.formatted(url));
            assertEquals("{\"value\":[{\"sku\":\"SKU-100\",\"more\":3,\"day\":\"2026-12-25\"}],\"other\":0}", result.toString());
        }
    }

    @Test
    void valuesAreSent() throws Exception
    {
        var sent = new ArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            sent.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("X-Version") + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] answer = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(201, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            var output = this.run("""
                connections:
                  api: { type: http, config: { base: "http://localhost:%d/v1", headers: [{ name: X-Version, value: "2" }] } }
                steps:
                  shop:   { type: flow.input-string, config: { key: shop, default: "a&b" } }
                  orders: { type: flow.list, config: { items: [{ id: 12, amount: 1800 }, { id: 13, amount: 20 }] } }
                  table:  { type: dflib.table, in: orders }
                  large:  { type: dflib.where, in: table, config: { condition: "castAsLong(amount) >= 1000" } }
                  text:   { type: dflib.select, in: large, config: { columns: "concat('Large order ', id, ': ', amount, ' EUR') as text" } }
                  each:   { type: dflib.rows, in: text }
                  sent:   { type: http.send, in: each, config: { path: "orders?shop=${shop}" } }
                  answer: { type: commons.parse-json, in: sent }
                  result: { type: flow.collect-all, in: answer, config: { name: result } }
                """.formatted(server.getAddress().getPort()));
            assertEquals("[{\"ok\":true}]", output.get("result").toString());
            assertEquals(List.of("POST /v1/orders?shop=a%26b 2 {\"text\":\"Large order 12: 1800 EUR\"}"), sent);
        }
        finally {
            server.stop(0);
        }
    }

    /* As the docs tell: without dflib.concat, the file would only have the last page */
    @Test
    void pagesCanMakeOneFile() throws Exception
    {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] answer = (exchange.getRequestURI().toString().endsWith("2") ? "{\"orders\":[{\"id\":3}]}" : "{\"orders\":[{\"id\":1},{\"id\":2}],\"next\":\"orders?page=2\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            var output = this.run("""
                connections:
                  api: { type: http, config: { base: "http://localhost:%d/" } }
                steps:
                  page:   { type: http.pages, config: { path: orders, items: orders, next: next } }
                  table:  { type: dflib.table, in: page }
                  orders: { type: dflib.concat, in: table }
                  csv:    { type: dflib.write-csv, in: orders }
                  result: { type: flow.collect, in: csv, config: { name: result } }
                """.formatted(server.getAddress().getPort()));
            assertEquals(List.of("id", "1", "2", "3"), new String((byte[]) output.get("result"), StandardCharsets.UTF_8).lines().toList());
        }
        finally {
            server.stop(0);
        }
    }

    @Test
    void aCallIsTriedAgain() throws Exception
    {
        var asked = new AtomicInteger();
        var paths = new ArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().toString());
            byte[] answer = "{\"tags\":[\"a\",\"b\"]}".getBytes(StandardCharsets.UTF_8);
            /* The first two of three fail */
            exchange.sendResponseHeaders(asked.incrementAndGet() % 3 == 0 ? 200 : 503, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            var flow = """
                connections:
                  api: { type: http, config: { base: "http://localhost:%d/v1" } }
                steps:
                  name: { type: flow.text, config: { text: a/b c } }
                  page:
                    type: http.get-each
                    in: name
                    config: { path: "tags/{}" }
                    with:
                      resilience.retry: { attempts: %d, pause: PT0.01S }
                      resilience.breaker: { calls: 10 }
                      resilience.limit: { after: PT5S }
                  value: { type: commons.parse-json, in: page }
                  tags: { type: flow.field, in: value, config: { field: tags } }
                  each: { type: flow.each, in: tags }
                  result: { type: flow.all, in: each }
                """;
            int port = server.getAddress().getPort();
            assertEquals("[\"a\",\"b\"]", this.value(flow.formatted(port, 3)).toString());
            assertEquals(List.of("/v1/tags/a%2Fb%20c", "/v1/tags/a%2Fb%20c", "/v1/tags/a%2Fb%20c"), paths);
            assertThrows(RunException.class, () -> this.run(flow.formatted(port, 2)));
            assertEquals(5, asked.get());

            /* The third of three answers: the second page is asked for again */
            this.run("""
                connections:
                  api: { type: http, config: { base: "http://localhost:%d/v1" } }
                steps:
                  page: { type: http.get, config: { path: tags }, with: { resilience.retry: { attempts: 3, pause: PT0.01S } } }
                  value: { type: commons.parse-json, in: page }
                  other: { type: http.get-each, in: value, config: { path: "near/{tags.1}?to={tags.0}" }, with: { resilience.retry: { attempts: 3, pause: PT0.01S } } }
                  result: { type: commons.parse-json, in: other }
                """.formatted(port));
            assertEquals("/v1/near/b?to=a", paths.getLast());

            /* All the rows of a table in one call. What a value has in it doesn't make it two */
            this.run("""
                connections:
                  api: { type: http, config: { base: "http://localhost:%d/v1" } }
                steps:
                  products: { type: jdbc.query, config: { sql: "select sku, case when sku = 'SKU-100' then 'x' else 'y,z' end as b from products where sku < 'SKU-102' order by sku" } }
                  table: { type: dflib.table-all, in: products }
                  other: { type: http.get-each, in: table, config: { path: "near?to={sku}&b={b}" }, with: { resilience.retry: { attempts: 3, pause: PT0.01S } } }
                  result: { type: commons.parse-json, in: other }
                """.formatted(port));
            assertEquals("/v1/near?to=SKU-100,SKU-101&b=x,y%2Cz", paths.getLast());
        }
        finally {
            server.stop(0);
        }
    }

    @Test
    void aSiteIsCrawledWithinItsLimits() throws Exception
    {
        var asked = new CopyOnWriteArrayList<String>();
        var pages = Map.of(
            "/robots.txt", "User-agent: *\nDisallow: /docs/secret",
            "/docs/", """
                <title>Home</title><a href="a">A</a> <a href="a#part">A again</a> <a href="b?x=1&amp;y=2">B</a> <a href="secret">S</a> <a href="/admin">Out</a>
                <a href="https://elsewhere.example/">Else</a> <a href="mailto:me@site.example">Me</a> <a href="gone">Gone</a> <a href="old">Old</a> <a href="bad%00link">Bad</a> <img src="logo.png">""",
            "/docs/a", "<title>A</title><a href='.'>Home</a><a href='deep'>Deep</a>",
            "/docs/b?x=1&y=2", "<title>B</title>",
            "/docs/new", "<title>New</title>",
            "/docs/deep", "<title>Deep</title><a href='deeper'>Deeper</a>"
        );
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            var path = exchange.getRequestURI().toString();
            asked.add(path);
            byte[] answer = pages.getOrDefault(path, "").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            if (path.equals("/docs/old"))
                exchange.getResponseHeaders().add("Location", "new");
            exchange.sendResponseHeaders(path.equals("/docs/old") ? 302 : pages.containsKey(path) ? 200 : 404, answer.length == 0 ? -1 : answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        try {
            var site = "steps:\n  address: { type: flow.text, config: { text: 'http://localhost:" + server.getAddress().getPort() + "/docs/' } }\n";
            var found = this.value(site + """
                  pages: { type: crawl.follow, in: address, config: { depth: 2, pause: PT0.001S } }
                  titles: { type: crawl.extract, in: pages, config: { fields: [{ name: title, select: title }] } }
                  result: { type: flow.all, in: titles }
                """);
            assertEquals(List.of("Home", "A", "B", "New", "Deep"), found.valueStream().map(page -> page.get("title").asString()).toList());
            assertEquals(List.of("/robots.txt", "/docs/", "/docs/a", "/docs/b?x=1&y=2", "/admin", "/docs/gone", "/docs/old", "/docs/new", "/docs/bad%00link", "/docs/deep"), asked);

            assertEquals(2, this.value(site + """
                  pages: { type: crawl.follow, in: address, config: { pages: 2, pause: PT0.001S, matching: /docs/ } }
                  result: { type: flow.count, in: pages }
                """).intValue());
            assertEquals("[\"https://elsewhere.example/\"]", this.value(site + """
                  page: { type: crawl.page, in: address }
                  links: { type: crawl.links, in: page, config: { links: OTHER_SITES } }
                  result: { type: flow.all, in: links }
                """).toString());
            assertEquals(2, this.value(site + """
                  page: { type: crawl.page, in: address }
                  pages: { type: crawl.follow, in: page, config: { pages: 2, pause: PT0.001S } }
                  result: { type: flow.count, in: pages }
                """).intValue());
            var refused = assertThrows(RunException.class, () -> this.run(site + """
                  page: { type: crawl.page, in: address }
                  fields: { type: crawl.extract, in: page, config: { fields: [{ name: title, select: title }] } }
                  pages: { type: crawl.follow, in: fields }
                """));
            assertEquals("it takes an address or a page, but got a LinkedHashMap", refused.getCause().getMessage());
            for (var path : List.of("secret", "nope"))
                assertThrows(RunException.class, () -> this.run(site.replace("/docs/", "/docs/" + path) + "  pages: { type: crawl.follow, in: address }\n  result: { type: flow.count, in: pages }\n"), path);
            assertThrows(RunException.class, () -> this.run(site.replace("http://localhost", "localhost") + "  page: { type: crawl.page, in: address }\n"));
        }
        finally {
            server.stop(0);
        }
    }

    /* The first letters come at once: the time is for the whole page. A site that stops answering isn't one that was read */
    @Test
    void aPageThatIsTooSlowIsLeftOut() throws Exception
    {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            var path = exchange.getRequestURI().toString();
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(path.equals("/robots.txt") ? 404 : 200, 0);
            try (var body = exchange.getResponseBody()) {
                body.write(("<title>" + path + "</title>").getBytes(StandardCharsets.UTF_8));
                body.flush();
                if (path.contains("slow"))
                    LockSupport.parkNanos(Duration.ofSeconds(3).toNanos());
                body.write((path.equals("/") ? "<a href='slow'>S</a><a href='fast'>F</a>" : path.equals("/down") ? "<a href='slow1'/><a href='slow2'/><a href='slow3'/><a href='slow4'/><a href='slow5'/><a href='fast'/>" : "").getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();
        try {
            var site = "steps:\n  address: { type: flow.text, config: { text: 'http://localhost:" + server.getAddress().getPort() + "/' } }\n";
            var follow = "  pages: { type: crawl.follow, in: address, config: { pause: PT0.001S, timeout: PT0.2S } }\n  result: { type: flow.count, in: pages }\n";
            assertEquals(2, this.value(site + follow).intValue());

            var down = assertThrows(RunException.class, () -> this.run(site.replace("/'", "/down'") + follow)).getCause().getMessage();
            assertTrue(down.startsWith("The crawl stops: 5 pages in a row can't be read, after 1 that could. The last one is ") && down.endsWith("/slow5: it takes more than 0.2 s"), down);
            for (var step : List.of(follow, "  page: { type: crawl.page, in: address, config: { timeout: PT0.2S } }\n"))
            {
                var alone = assertThrows(RunException.class, () -> this.run(site.replace("/'", "/slow'") + step)).getCause().getMessage();
                assertTrue(alone.endsWith("/slow can't be read: it takes more than 0.2 s"), alone);
            }
        }
        finally {
            server.stop(0);
        }
    }

    @Test
    void itemsAreTakenFromAnXmlDocument() throws Exception
    {
        Files.writeString(this.folder.resolve("feed.xml"), """
            <?xml version="1.0"?><!DOCTYPE feed [<!ENTITY leak SYSTEM "file:///etc/hosts">]>
            <feed xmlns:dc="urn:dc"><item id="1"><title>One</title><dc:date>2026-12-26</dc:date><tag>a</tag><tag>b</tag></item><item id="2"><title>&leak;</title></item></feed>
            """);
        var flow = """
            steps:
              name: { type: flow.text, config: { text: feed.xml } }
              file: { type: files.read, in: name }
              feed: { type: crawl.parse, in: file, config: { as: XML } }
              items:
                type: crawl.extract-each
                in: feed
                config:
                  each: item
                  fields: [{ name: id, attribute: id }, { name: title, select: title }, { name: day, select: "dc|date" }, { name: tags, select: tag, all: true }]
              result: { type: flow.all, in: items }
            """;
        var items = this.value(flow);
        assertEquals("{\"id\":\"1\",\"title\":\"One\",\"day\":\"2026-12-26\",\"tags\":[\"a\",\"b\"]}", items.get(0).toString());
        /* Nothing is read for an entity of the document */
        assertEquals("&leak;", items.get(1).get("title").asString());
        assertTrue(items.get(1).get("day").isNull());
        assertEquals(1, this.value(flow.replace("\"dc|date\" }", "\"dc|date\", required: true }")).size());

        var problems = this.types.check(FlowDefinition.ofYaml(flow.replace("each: item", "each: \"item[\""))).problems();
        assertTrue(problems.stream().anyMatch(problem -> problem.message().contains("isn't a CSS selector")), problems.toString());
    }

    /** Zips the files of a folder, as a partner could send them. */
    private void zip(String from, String to) throws IOException
    {
        try (var zip = new ZipOutputStream(Files.newOutputStream(this.folder.resolve(to))); var files = Files.list(this.folder.resolve(from))) {
            for (var file : files.toList())
            {
                zip.putNextEntry(new ZipEntry(file.getFileName().toString()));
                Files.copy(file, zip);
            }
        }
    }

    /** The items of two streams match in no particular order. */
    private static String sorted(JsonNode rows)
    {
        return rows.valueStream().sorted((a, b) -> a.get("id").asString().compareTo(b.get("id").asString())).toList().toString().replace(", {", ",{");
    }

    /** As a run would show it: what the step {@code result} gives. */
    private JsonNode value(String yaml) throws Exception
    {
        return Values.kept("collected", this.run(yaml + "  collected: { type: flow.collect, in: result, config: { name: result } }\n").get("result"), ROOM).value();
    }

    private Output run(String yaml) throws Exception
    {
        var flow = FlowDefinition.ofYaml(yaml).within(this.world.connections());
        var checked = this.types.check(flow).forRun(Map.of());
        assertEquals(List.<Problem>of(), checked.problems());
        try (var connections = checked.connect(this.world.secrets())) {
            return Flow.createParallel(Concurrency.of(8), checked.build(connections.and(FlowTypes.FLOW.with((_, _) -> {})))).run(checked.input());
        }
    }
}
