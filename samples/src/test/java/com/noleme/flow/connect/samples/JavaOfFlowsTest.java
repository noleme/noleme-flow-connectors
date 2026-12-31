package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.crawl.WebPage;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.FlowModule.Resource;
import com.noleme.flow.connect.module.code.JavaCode;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.internal.step.StepClass;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableProvider;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.connect.s3.module.S3Module;
import com.noleme.flow.connect.support.FakeS3;
import com.noleme.flow.io.output.Output;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import org.dflib.DataFrame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.services.s3.S3Client;
import tech.tablesaw.api.Table;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java of a flow is compiled and run here: it has to give what the flow gives.
 */
class JavaOfFlowsTest
{
    @TempDir
    private Path dir;

    private static final FlowTypes TYPES = new FlowTypes(FlowModule.all());

    private static final String STORE = """
        connections:
          store: { type: s3, config: { endpoint: "http://localhost:8334", accessKey: { secret: LOCAL_USER }, secretKey: { secret: LOCAL_PASSWORD } } }
        """;
    /* One of each type, for a step that needs one to find it */
    private static final String CONNECTIONS = STORE + """
          model: { type: agent, config: { model: { provider: COMPATIBLE, base: "http://localhost:11434/v1", name: small, timeout: PT1M }, servers: [{ name: tickets, address: "https://tickets.example.org/mcp", token: { secret: TICKETS }, tools: [search] }] } }
          data:  { type: files, config: { path: data } }
          shop:  { type: jdbc, config: { url: "jdbc:sqlite::memory:", user: me, password: { secret: SHOP } } }
          facts: { type: wikidata, config: { language: fr } }
          events: { type: kafka, config: { servers: "localhost:9092", login: { user: me, password: { secret: EVENTS }, mechanism: SCRAM_SHA_512 }, compression: ZSTD } }
          rates: { type: http, config: { base: "https://rates.example/", token: { secret: TOKEN }, key: { header: X-Shop, value: { secret: KEY } } } }
        """;

    /* What gives a value of each class that a step takes: a step, and its output */
    private static final Map<Class<?>, String> SOURCES = Map.of(
        Object.class, "text",
        String.class, "text",
        InputStream.class, "content",
        byte[].class, "bytes",
        Collection.class, "list",
        Iterable.class, "list",
        DataFrame.class, "table",
        Table.class, "sheet",
        S3Location.class, "place",
        WebPage.class, "page"
    );
    private static final String SOURCE_STEPS = """
          text:    { type: flow.text, config: { text: "a,b" } }
          content: { type: commons.open-text, in: text }
          bytes:   { type: commons.to-json, in: text }
          list:    { type: flow.list, config: { items: [a, b] } }
          table:   { type: dflib.table, in: list }
          sheet:   { type: tablesaw.read-csv, in: content }
          page:    { type: crawl.parse, in: content }
          place:   { type: s3.at, config: { bucket: lake, key: a } }
          texts:   { type: commons.lines, in: content }
          tables:  { type: dflib.read-csv, in: opened }
          opened:  { type: commons.open-text, in: texts }
        """;

    /* The others take none, or only what has a default */
    private static final Map<String, String> SETTINGS = Map.ofEntries(
        Map.entry("agent.ask", "{ prompt: Sum it up, effort: LOW }"),
        Map.entry("agent.extract", "{ prompt: Read it, instructions: Be exact, servers: [tickets], fields: [{ name: tone, choices: [kind, angry] }, { name: due, type: DATE }] }"),
        Map.entry("archive.unzip", "{ maxSize: 1000, atOnce: 2 }"),
        Map.entry("com.acme.calls.greeting", "{ name: ada }"),
        Map.entry("crawl.extract", "{ fields: [{ name: title, select: title, required: true }] }"),
        Map.entry("crawl.extract-each", "{ each: item, fields: [{ name: photo, attribute: src }] }"),
        Map.entry("crawl.follow", "{ depth: 1, matching: /products/, pause: PT1S }"),
        Map.entry("dflib.read-csv", "{ columns: [{ name: amount, type: INTEGER }], separator: ';' }"),
        Map.entry("dflib.one-table", "{ nameColumn: shop, csv: { columns: [{ name: day, type: DATE }] } }"),
        Map.entry("dflib.require-columns", "{ columns: [id, customer] }"),
        Map.entry("dflib.query", "{ where: price != null, by: [customer], values: 'customer, count() as sales', first: 10 }"),
        Map.entry("dflib.where", "{ condition: \"customer = 'ada \\\\\\\"the first\\\\\\\"'\" }"),
        Map.entry("dflib.select", "{ columns: 'customer, long(amount) / 100 as euros' }"),
        Map.entry("dflib.aggregate", "{ by: [], values: count() as orders }"),
        Map.entry("dflib.sort", "{ by: long(amount) desc }"),
        Map.entry("dflib.join", "{ on: [sku], how: LEFT }"),
        Map.entry("files.open", "{ glob: '*.csv', atOnce: 4 }"),
        Map.entry("files.save", "{ into: done }"),
        Map.entry("files.write-lines", "{ gzip: true }"),
        Map.entry("flow.enrich", "{ on: customer, otherOn: name, unmatched: LEAVE_OUT }"),
        Map.entry("flow.field", "{ field: customer.name }"),
        Map.entry("flow.join", "{ how: KEYED, on: id }"),
        Map.entry("flow.pair", "{ value: order }"),
        Map.entry("flow.per-period", "{ every: PT1H }"),
        Map.entry("flow.slow-down", "{ each: PT0.2S }"),
        Map.entry("http.get", "{ path: rates }"),
        Map.entry("http.get-each", "{ path: 'products/{}' }"),
        Map.entry("http.send", "{ path: 'orders/{id}', method: PUT, body: FORM, headers: [{ name: Idempotency-Key, value: '{id}' }] }"),
        Map.entry("http.pages", "{ path: orders, items: orders, next: next }"),
        Map.entry("http.numbered-pages", "{ path: 'orders?offset={}', first: 0, step: 100 }"),
        Map.entry("jdbc.query", "{ sql: \"select 'a \\\"b\\\"'\" }"),
        Map.entry("jdbc.query-each", "{ sql: 'select * from orders where id = :id' }"),
        Map.entry("jdbc.lookup", "{ sql: 'select * from orders where id = :id' }"),
        Map.entry("jdbc.write", "{ sql: 'insert into orders values (:id)' }"),
        Map.entry("jdbc.write-each", "{ sql: 'insert into orders values (:id)' }"),
        Map.entry("kafka.available", "{ topic: orders, group: totals, start: LATEST, limit: 10, idleAfter: PT5S }"),
        Map.entry("kafka.read", "{ topic: orders, group: totals }"),
        Map.entry("kafka.send", "{ topic: orders, key: id }"),
        Map.entry("kafka.send-all", "{ topic: orders }"),
        Map.entry("s3.at", "{ bucket: lake, key: a/ }"),
        Map.entry("s3.under", "{ bucket: lake, path: 'a/{}/' }"),
        Map.entry("s3.write", "{ ifAbsent: true }"),
        Map.entry("s3.save-all", "{ bucket: lake, prefix: a/ }"),
        Map.entry("s3.move", "{ bucket: lake, prefix: a/ }"),
        Map.entry("s3.missing", "{ bucket: lake, prefix: a/ }"),
        Map.entry("tablesaw.read-csv", "{ columns: [{ name: amount, type: INTEGER, header: Amount }], separator: ';' }"),
        Map.entry("tablesaw.one-table", "{ nameColumn: shop, csv: { charset: ISO-8859-1 } }"),
        Map.entry("tablesaw.summarize", "{ by: [customer], of: [amount], functions: [SUM, MAX] }"),
        Map.entry("tablesaw.sort", "{ by: [-amount] }"),
        Map.entry("wikidata.find", "{ is: [Q515], where: [{ property: P17, value: Q38 }], properties: [{ name: population, property: P1082 }], sort: population desc }"),
        Map.entry("wikidata.links", "{ properties: [P737], depth: 2 }"),
        Map.entry("wikidata.query", "{ sparql: SELECT }")
    );

    private static final String ORDERS = """
        description: Reads one day of orders, and separates those that can be right from the others.
        steps:
          day:     { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
          where:   { type: s3.under, in: day, config: { bucket: orders, path: "{}/" } }
          files:   { type: s3.open, connection: store, in: where, config: { atOnce: 3 } }
          text:    { type: commons.gunzip, in: files.content }
          lines:   { type: commons.json-values, in: text }
          of-a-file: { type: dflib.table-all, in: lines }
          orders:  { type: dflib.concat, in: of-a-file }
          can-be-right: { type: dflib.where, in: orders, config: { condition: long(amount) > 0 } }
          cannot:  { type: dflib.where, in: orders, config: { condition: long(amount) <= 0 } }
          right:   { type: flow.collect, in: can-be-right, config: { name: right } }
          wrong:   { type: flow.collect, in: cannot, config: { name: wrong } }
        """;

    /* As a person would write it: it is a sample of the documentation */
    @Test
    void theCallsFollowEachOther() throws Exception
    {
        var sample = Files.readString(Path.of("src/main/java/com/noleme/flow/connect/samples/OrdersOfTheDay.java"));
        assertEquals(sample, "package com.noleme.flow.connect.samples;\n\n" + written("orders-of-the-day", STORE + ORDERS).text());
    }

    @Test
    void itGivesWhatTheFlowGives() throws Exception
    {
        try (var fake = new FakeS3(); var client = fake.builder().build()) {
            fake.bucket("orders").put("2026-12-25/a.json.gz", gzip("{\"id\":1,\"amount\":1500}\n{\"id\":2,\"amount\":0}\n"));
            fake.bucket("orders").put("2026-12-25/b.json.gz", gzip("{\"id\":3,\"amount\":200}\n"));
            fake.bucket("orders").put("2026-12-26/c.json.gz", gzip("{\"id\":4,\"amount\":1}\n"));

            var flow = TYPES.check(FlowDefinition.ofYaml(STORE + ORDERS)).forRun(Map.of("day", "2026-12-25"));
            var ofFlow = Flow.createPipeline(flow.build(new Resource<>(new S3Module(), Optional.of("store"), client))).run(flow.input());
            var ofJava = this.run(written("orders", STORE + ORDERS), new Class<?>[] {S3Client.class, LocalDate.class}, client, LocalDate.parse("2026-12-25"));

            assertEquals("[{\"id\":1,\"amount\":1500},{\"id\":3,\"amount\":200}]", ofJava.get("right"));
            assertEquals("[{\"id\":2,\"amount\":0}]", ofJava.get("wrong"));
            assertEquals(json(ofFlow.get("right")), ofJava.get("right"));
            assertEquals(json(ofFlow.get("wrong")), ofJava.get("wrong"));
        }
    }

    /* Each on its own, with what gives it a value: a step that is added is there too, and needs its settings above if it has some */
    @Test
    void everyStepThatIsAClassCanBeWritten() throws Exception
    {
        var all = new ArrayList<JavaCode.Written>();
        for (var module : Stream.concat(Stream.of(FlowTypes.FLOW), FlowModule.all().stream()).toList())
            for (var type : module.types())
            {
                if (type.step().isEmpty())
                    continue;
                var name = module.name().inFiles() + "." + type.name();
                boolean isOfStream = type.step().map(StepClass::kind).orElseThrow() == Kind.ACCUMULATE;
                var in = type.inputs().stream()
                    .map(port -> isOfStream ? (port.type() == DataFrame.class ? "tables" : "texts") : SOURCES.getOrDefault(port.type(), "text"))
                    .collect(Collectors.joining(", ", "[", "]"));
                all.add(written(name, CONNECTIONS + "steps:\n" + SOURCE_STEPS.indent(2) + "    tried: { type: " + name + ", in: " + in + ", config: " + SETTINGS.getOrDefault(name, "{}") + " }\n"));
            }
        assertTrue(all.size() >= 86, all.size() + " steps");
        this.compile(all);
    }

    /* Texts that Java would read otherwise, names that it keeps for itself, and what noleme-flow does without a module */
    @Test
    void theStepsOfAnyFlow() throws Exception
    {
        var yaml = """
            description: 'What Java has its own idea of: */ and \\u0041'
            steps:
              class:     { type: flow.input-string, config: { key: new, default: "it's \\"new\\" \\\\u0041" } }
              value:     { type: flow.input-number, config: { key: most, default: 12.5 } }
              which:     { type: flow.input-choice, config: { key: which, choices: [a, b] } }
              many:      { type: flow.input-list, config: { key: many, default: [x, y] } }
              block:     { type: flow.text, config: { text: "one \\n\\n  \\"\\"\\"\\" two\\\\\\r\\n\\tthree " } }
              ended:     { type: flow.text, config: { text: "one\\n two\\n" } }
              number:    { type: flow.number, config: { number: 3 } }
              date:      { type: flow.date, config: { date: 2026-12-25 } }
              list:      { type: flow.list, config: { items: [1, 2.5, true, text, [nested], { b: "it's \\\\ \\"1\\"", a: [null, 1.10] }] } }
              content:   { type: commons.open-text, in: block }
              lines:     { type: commons.lines, in: content, maxParallelism: 2 }
              all:       { type: flow.all, in: lines }
              count:     { type: flow.count, in: lines }
              later:     { type: flow.wait-for, in: [number, count] }
              json:      { type: commons.parse-json, in: other, nonFatal: true }
              other:     { type: commons.open-text, in: ended }
              or-text:   { type: flow.or, in: [json, date] }
              fallback:  { type: flow.or-else, in: json, config: { value: { b: nothing, a: 1 } } }
              table:     { type: dflib.table, in: fallback, nonFatal: true }
              r1: { type: flow.collect, in: class, config: { name: class } }
              r2: { type: flow.collect, in: value, config: { name: to-string } }
              r3: { type: flow.collect, in: which, config: { name: which } }
              r4: { type: flow.collect, in: many, config: { name: many } }
              r5: { type: flow.collect, in: block, config: { name: block } }
              r6: { type: flow.collect, in: ended, config: { name: ended } }
              r7: { type: flow.collect, in: list, config: { name: list } }
              r8: { type: flow.collect, in: all, config: { name: all } }
              r9: { type: flow.collect-all, in: lines, config: { name: lines } }
              r10: { type: flow.collect, in: later, config: { name: later } }
              r11: { type: flow.collect, in: or-text, config: { name: or-text } }
            """;
        var flow = TYPES.check(FlowDefinition.ofYaml(yaml)).forRun(Map.of("which", "b"));
        var ofFlow = Flow.createPipeline(flow.build()).run(flow.input());
        var code = written("9 string's", yaml);
        var ofJava = this.run(code, new Class<?>[] {String.class, BigDecimal.class, String.class, Collection.class}, "it's \"new\" \\u0041", new BigDecimal("12.5"), "b", List.of("x", "y"));

        assertEquals("The9StringS", code.className());
        assertEquals(11, ofJava.size());
        flow.results().keySet().forEach(name -> assertEquals(json(ofFlow.get(name)), ofJava.values().stream().skip(List.copyOf(flow.results().keySet()).indexOf(name)).findFirst().orElseThrow(), name));
    }

    /* Items of any class, whose fields are read as JSON */
    @Test
    void whatAFlowDoesWithItsItems() throws Exception
    {
        var yaml = """
            steps:
              list:     { type: flow.list, config: { items: [{ id: 1, customer: ada, at: 2026-12-25T08:00:00Z }, { id: 2, customer: bob, at: 2026-12-25T08:50:00Z }, { id: 3, customer: ada, at: 2026-12-25T09:10:00Z }] } }
              paid:     { type: flow.list, config: { items: [{ order: 1, amount: 5, at: 2026-12-25T08:01:00Z }, { order: 1, amount: 7, at: 2026-12-25T08:02:00Z }, { order: 3, amount: 9, at: 2026-12-25T12:00:00Z }] } }
              customers: { type: flow.list, config: { items: [{ name: ada, city: Rennes }] } }
              each:     { type: flow.each, in: list }
              orders:   { type: flow.timed, in: each, config: { field: at, late: PT0S } }
              each-paid: { type: flow.each, in: paid }
              payments: { type: flow.timed, in: each-paid, config: { field: at, late: PT0S }, nonFatal: true }
              every:    { type: flow.join-streams, in: [orders, payments], config: { on: id, otherOn: order, within: PT30M } }
              latest:   { type: flow.join-streams, in: [orders, payments], config: { on: id, otherOn: order, within: PT30M, which: LATEST } }
              matches:  { type: flow.join-streams, in: [orders, payments], config: { on: id, otherOn: order, within: PT30M, which: ALL } }
              hours:    { type: flow.per-period, in: orders, config: { every: PT1H } }
              sizes:    { type: flow.pair, in: [hours.start, hours.items], config: { value: start, other: orders } }
              known:    { type: flow.enrich, in: [each, customers], config: { on: customer, otherOn: name, unmatched: LEAVE_OUT } }
              city:     { type: flow.field, in: known, config: { field: city } }
              joined:   { type: flow.join, in: [list, customers], config: { how: KEYED_LEFT, on: customer, otherOn: name } }
              text:     { type: flow.text, config: { text: "a, b" } }
              parts:    { type: flow.split, in: text }
              part:     { type: flow.each, in: parts }
              r1: { type: flow.collect-all, in: every, config: { name: every } }
              r2: { type: flow.collect-all, in: latest, config: { name: latest } }
              r3: { type: flow.collect-all, in: matches, config: { name: matches } }
              r4: { type: flow.collect-all, in: sizes, config: { name: sizes } }
              r5: { type: flow.collect-all, in: city, config: { name: cities } }
              r6: { type: flow.collect, in: joined, config: { name: joined } }
              r7: { type: flow.collect-all, in: part, config: { name: letters } }
            """;
        var flow = TYPES.check(FlowDefinition.ofYaml(yaml)).forRun(Map.of());
        var ofFlow = Flow.createPipeline(flow.build()).run(flow.input());
        var code = written("items", yaml);
        var ofJava = this.run(code, new Class<?>[0]);

        assertEquals("[\"Rennes\",\"Rennes\"]", ofJava.get("cities"));
        assertEquals(7, ofJava.size());
        ofJava.forEach((name, json) -> assertEquals(json(ofFlow.get(name)), json, name));
        assertTrue(code.text().contains("Recipient<Collection<String>> letters"), code.text());
        assertTrue(code.text().contains(".timed(new FlowReadTime<>(\"at\"), Watermarks.bounded(Duration.ofSeconds(0))).nonFatal()"), code.text());
    }

    /* Nothing leads to them from a result: a run is given them as they are */
    @Test
    void aFlowWithoutResultsGivesItsNodes() throws Exception
    {
        try (var fake = new FakeS3(); var client = fake.builder().build()) {
            fake.bucket("lake").put("a", new byte[1]);
            fake.bucket("lake").put("b", new byte[1]);
            var code = written("clean", STORE + """
                steps:
                  one:   { type: s3.at, config: { bucket: lake, key: a } }
                  gone:  { type: s3.delete, in: one }
                  other: { type: s3.at, config: { bucket: lake, key: b } }
                  too:   { type: s3.delete, in: other }
                """);
            assertTrue(this.run(code, new Class<?>[] {S3Client.class}, client).isEmpty());
            assertTrue(fake.bucket("lake").isEmpty(), code.text());
        }
    }

    /* An input is a text, a number, a date or a list, and each setting has a type of its own */
    @Test
    void aSettingCanNameAnInput() throws Exception
    {
        var yaml = CONNECTIONS + """
            steps:
              name:   { type: flow.input-string, config: { key: name, default: "it's \\"a\\"" } }
              most:   { type: flow.input-number, config: { key: most, default: 2 } }
              day:    { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
              pause:  { type: flow.input-string, config: { key: pause, default: PT0.001S } }
              columns: { type: flow.input-list, config: { key: columns, default: [name, day] } }
              json:   { type: flow.input-json, config: { key: json, default: { id: 1 } } }
              any:    { type: flow.input-list, config: { key: any, of: JSON, default: [{ name: ada, day: 1, n: 1.50 }, { name: bob, day: 2, n: 3 }, { name: bob, day: 3, n: 4 }] } }
              how:    { type: flow.input-choice, config: { key: how, choices: [LEFT, INNER], default: LEFT } }
              text:   { type: flow.text, config: { text: "a ${name}/${day}/${ most }.csv $${name}\\n${most}${most}" } }
              numbers: { type: flow.text, config: { text: "${most}${day}" } }
              number: { type: flow.number, config: { number: "${most}" } }
              date:   { type: flow.date, config: { date: "${day}" } }
              list:   { type: flow.list, config: { items: ["${name}", "${day}", "${most}", "x${most}"] } }
              all:    { type: flow.list, config: { items: "${any}" } }
              table:  { type: dflib.table, in: any }
              has:    { type: dflib.require-columns, in: table, config: { columns: "${columns}" } }
              few:    { type: dflib.query, in: has, config: { where: "long(day) <= ${most}", columns: "name, day", first: "${most}" } }
              both:   { type: dflib.join, in: [few, table], config: { on: [day], how: "${how}" } }
              each:   { type: flow.each, in: list }
              slowly: { type: flow.slow-down, in: each, config: { each: "${pause}" } }
              opened: { type: commons.open-text, in: name }
              gone:   { type: commons.parse-json, in: opened, nonFatal: true }
              instead: { type: flow.or-else, in: gone, config: { value: "${name}" } }
              kept:   { type: flow.or-else, in: gone, config: { value: "${json}" } }
              read:   { type: kafka.available, connection: events, config: { topic: "orders-${day}", group: totals, limit: "${most}" } }
              seen:   { type: flow.sample, in: read, config: { name: "read ${day}", last: "${most}" } }
              r1: { type: flow.collect, in: text, config: { name: text } }
              r2: { type: flow.collect, in: numbers, config: { name: numbers } }
              r3: { type: flow.collect, in: number, config: { name: number } }
              r4: { type: flow.collect, in: date, config: { name: date } }
              r5: { type: flow.collect, in: list, config: { name: list } }
              r6: { type: flow.collect, in: all, config: { name: all } }
              r7: { type: flow.collect, in: both, config: { name: both } }
              r8: { type: flow.collect-all, in: slowly, config: { name: slowly } }
              r9: { type: flow.collect, in: instead, config: { name: instead } }
              r10: { type: flow.collect, in: kept, config: { name: kept } }
              r11: { type: flow.collect, in: json, config: { name: json } }
            """;
        var code = written("named", yaml);
        assertTrue(code.text().contains("\"a \" + name + \"/\" + day + \"/\" + most + "), code.text());
        assertTrue(code.text().contains("\"\" + most + day"), code.text());
        assertTrue(code.text().contains("Duration.parse(pause)"), code.text());

        /* Without what reads a topic, which has no broker here */
        var withoutTopic = yaml.lines().filter(line -> !line.contains("read:") && !line.contains("seen:")).collect(Collectors.joining("\n"));
        this.assertGivesTheSame(withoutTopic, Map.of(), Map.of(
            "name", "b", "most", "3", "day", "2026-12-26", "pause", "PT0S", "columns", "day", "json", "[2, \"b\"]", "any", "[{\"day\":5,\"name\":\"eve\"}]", "how", "INNER"
        ), new Class<?>[] {String.class, BigDecimal.class, LocalDate.class, String.class, Collection.class, Object.class, Collection.class, String.class},
            "b", new BigDecimal("3"), LocalDate.parse("2026-12-26"), "PT0S", List.of("day"), Items.read("[2, \"b\"]"), Items.list("[{\"day\":5,\"name\":\"eve\"}]"), "INNER");
        this.compile(List.of(code));
    }

    /* It stays out of the SQL there too */
    @Test
    void anInputOfTheSqlIsGivenApart() throws Exception
    {
        var code = written("queries", CONNECTIONS + """
            steps:
              day:   { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
              most:  { type: flow.input-number, config: { key: most, default: 2 } }
              read:  { type: jdbc.query, config: { sql: "select * from orders where day = ${day} and at < '${ day } 12:00' limit ${most}" } }
              each:  { type: jdbc.query-each, in: read, config: { sql: "select * from lines where of = :id and n < ${most}" } }
              plain: { type: jdbc.query-each, in: each, config: { sql: "select '$${day}' where 1 = :n" } }
              kept:  { type: flow.collect-all, in: plain, config: { name: lines } }
            """);
        for (var call : List.of(
            "new JdbcQueryRows(shop, \"select * from orders where day = ${day} and at < '${ day } 12:00' limit ${most}\", Map.of(\"day\", day, \"most\", most))",
            "new JdbcQueryItems<>(shop, \"select * from lines where of = :id and n < ${most}\", Map.of(\"most\", most))",
            "new JdbcQueryItems<>(shop, \"select '$${day}' where 1 = :n\")"
        ))
            assertTrue(code.text().contains(call), code.text());
        this.compile(List.of(code));
    }

    @Test
    void aStepCanBeCalledThroughAnother() throws Exception
    {
        var yaml = """
            steps:
              times:  { type: flow.input-number, config: { key: times, default: 2 } }
              text:   { type: flow.text, config: { text: "{" } }
              opened: { type: commons.open-text, in: text }
              read:
                type: commons.parse-json
                in: opened
                with: { resilience.retry: { attempts: "${times}", pause: PT0.001S }, resilience.breaker: { calls: 5 }, resilience.limit: { after: PT5S } }
                nonFatal: true
              instead: { type: flow.or-else, in: read, config: { value: nothing } }
              r1: { type: flow.collect, in: instead, config: { name: read } }
            """;
        var code = written("wrapped", yaml);
        /* A line for each step. The attempts are around the breaker, which is around the limit, whatever the order in the file */
        assertTrue(code.text().contains("\n            .pipe(new CommonsParseJson())"
            + ".with(new ResilienceLimit(Duration.ofSeconds(5)))"
            + ".with(new ResilienceBreaker(5, 50, Duration.ofSeconds(30)))"
            + ".with(new ResilienceRetry(times.intValueExact(), Duration.ofMillis(1), 2.0)).nonFatal()\n"
        ), code.text());
        this.assertGivesTheSame(yaml, Map.of(), Map.of(), new Class<?>[] {BigDecimal.class}, new BigDecimal(2));
    }

    /* Of a list, a line that isn't JSON, a number and a text, which have no fields */
    @Test
    void theFailuresOfAStepHaveVariables() throws Exception
    {
        var yaml = """
            steps:
              text:   { type: flow.text, config: { text: "{\\"id\\": 1, \\"late\\": true}\\n{\\n{\\"late\\": true}\\n{\\"late\\": false}\\n[]" } }
              file:   { type: commons.open-text, in: text }
              lines:  { type: commons.lines, in: file }
              line:   { type: commons.open-text, in: lines }
              read:   { type: commons.parse-json, in: line, onError: { failed: } }
              late:   { type: flow.field, in: read, config: { field: late }, onError: { failed: { type: RuntimeException } } }
              is-late: { type: flow.or-else, in: late, config: { value: false } }
              id:
                type: flow.field
                in: read
                config: { field: id }
                nonFatal: true
                onError:
                  early: { matching: 'late.*false' }
                  other: { if: late }
              bad:    { type: flow.wait-for, in: [lines, read.failed] }
              r1: { type: flow.collect-all, in: bad, config: { name: bad } }
              r2: { type: flow.collect-all, in: id, config: { name: ids } }
              r3: { type: flow.collect-all, in: id.early, config: { name: early } }
              r4: { type: flow.collect-all, in: id.other, config: { name: other } }
              r5: { type: flow.collect-all, in: late.failed, config: { name: neither } }
            """;
        var code = written("branched", yaml);
        assertTrue(code.text().contains("""
            \n        var early = id.failures(Failed.matching("late.*false")).pipe(Failed::of);
                    var other = id.failures(late, Boolean.TRUE::equals).pipe(Failed::of);
                    id.nonFatal();
            """), code.text());
        this.assertGivesTheSame(yaml, Map.of(), Map.of(), new Class<?>[0]);
    }

    @Test
    void aFlowThatIsAStepIsAMethod() throws Exception
    {
        /* Several results, one, none, and one that has another inside */
        var flows = Map.of(
            "split-orders", """
                description: Separates the orders
                steps:
                  rows:  { type: flow.input-list, config: { key: rows, of: JSON, default: [{ id: 1, amount: 5 }] } }
                  least: { type: flow.input-number, config: { key: least, default: 1 } }
                  table: { type: dflib.table, in: rows }
                  many:  { type: dflib.where, in: table, config: { condition: "long(amount) >= ${least}" } }
                  few:   { type: dflib.where, in: table, config: { condition: "long(amount) < ${least}" } }
                  r1: { type: flow.collect, in: many, config: { name: right } }
                  r2: { type: flow.collect, in: few, config: { name: to-string } }
                """,
            "name-of", """
                steps:
                  day:  { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
                  kind: { type: flow.input-string, config: { key: kind, default: orders } }
                  tags: { type: flow.input-list, config: { key: tags, default: [a] } }
                  text: { type: flow.text, config: { text: "${kind}.csv" } }
                  named: { type: flow.pair, in: [text, day], config: { value: name, other: day } }
                  with-tags: { type: flow.pair, in: [named, tags], config: { value: named, other: tags } }
                  r1: { type: flow.collect, in: with-tags, config: { name: name } }
                """,
            "both", """
                steps:
                  day:  { type: flow.input-date, config: { key: day, default: 2026-12-24 } }
                  one:  { type: flows.name-of, in: [day], config: { kind: "of-${day}" } }
                  two:  { type: flows.name-of, in: [day], config: { kind: other, tags: ["${day}", b] } }
                  three: { type: flows.name-of, config: { day: "${day}" }, inside: { text: { config: { text: other.json } } } }
                  r1: { type: flow.collect, in: one, config: { name: one } }
                  r2: { type: flow.collect, in: two, config: { name: two } }
                  r3: { type: flow.collect, in: three, config: { name: three } }
                """,
            /* It only links to its inputs: what they take can come during the run */
            "gathered", """
                steps:
                  day:   { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
                  label: { type: flow.input-string, config: { key: label, default: a } }
                  rate:  { type: flow.input-number, config: { key: rate, default: 1 } }
                  tags:  { type: flow.input-list, config: { key: tags, default: [a] } }
                  any:   { type: flow.input-list, config: { key: any, of: JSON, default: [1] } }
                  json:  { type: flow.input-json, config: { key: json } }
                  one:   { type: flow.pair, in: [day, label], config: { value: day, other: label } }
                  two:   { type: flow.pair, in: [rate, tags], config: { value: rate, other: tags } }
                  three: { type: flow.pair, in: [one, two], config: { value: one, other: two } }
                  four:  { type: flow.pair, in: [three, any], config: { value: three, other: any } }
                  five:  { type: flow.pair, in: [four, json], config: { value: four, other: json } }
                  r1: { type: flow.collect, in: five, config: { name: all } }
                """,
            "items", """
                steps:
                  list: { type: flow.input-list, config: { key: list, default: [a, b] } }
                  each: { type: flow.each, in: list }
                  r1: { type: flow.collect-all, in: each, config: { name: items } }
                """
        );
        var yaml = """
            steps:
              day:    { type: flow.input-date, config: { key: day, default: 2026-12-25 } }
              least:  { type: flow.input-number, config: { key: least, default: 3 } }
              list:   { type: flow.list, config: { items: [{ id: 1, amount: 5 }, { id: 2, amount: 1 }] } }
              orders: { type: flows.split-orders, in: [list, least] }
              again:  { type: flows.split-orders, config: { least: 6, rows: [{ id: 3, amount: 6 }] } }
              text:   { type: flow.text, config: { text: "2026-12-27" } }
              later:  { type: flow.field, in: text, config: { field: value } }
              names:  { type: flows.both, in: day }
              each:   { type: flow.each, in: list }
              sizes:  { type: flow.count, in: each }
              late:   { type: flows.gathered, in: [later, later, sizes, list, list, later] }
              early:  { type: flows.gathered, in: [day, text, least], config: { any: [{ a: 1 }], json: { a: 1 } } }
              limit:  { type: flows.split-orders, in: list, config: { least: 2 } }
              items:  { type: flows.items, in: list }
              r1: { type: flow.collect, in: orders.right, config: { name: right } }
              r2: { type: flow.collect, in: orders.to-string, config: { name: wrong } }
              r3: { type: flow.collect, in: again.right, config: { name: again } }
              r4: { type: flow.collect, in: names.one, config: { name: one } }
              r5: { type: flow.collect, in: names.two, config: { name: two } }
              r6: { type: flow.collect, in: names.three, config: { name: three } }
              r7: { type: flow.collect, in: late, config: { name: late } }
              r8: { type: flow.collect, in: early, config: { name: early } }
              r9: { type: flow.collect, in: limit.right, config: { name: limit } }
              r10: { type: flow.collect, in: items, config: { name: items } }
              r11: { type: flow.collect, in: sizes, config: { name: sizes } }
            """;
        var code = written("all", yaml, flows);
        assertTrue(code.text().contains("private record SplitOrders(FlowOut<DataFrame> right, FlowOut<DataFrame> toStringResult) {}"), code.text());
        assertTrue(code.text().contains("/**\n     * Separates the orders\n     */\n    private static SplitOrders splitOrders("), code.text());
        assertTrue(code.text().contains(" nameOf(LocalDate day, String kind, Collection<String> tags)"), code.text());
        this.assertGivesTheSame(yaml, flows, Map.of("day", "2026-12-28", "least", "4"), new Class<?>[] {LocalDate.class, BigDecimal.class}, LocalDate.parse("2026-12-28"), new BigDecimal(4));
    }

    /* A run only does what it is led to: nothing joins these steps to a result, and some are in another flow */
    @Test
    void whatNoResultLeadsToIsRunToo() throws Exception
    {
        var flows = Map.of(
            "delete", STORE + """
                steps:
                  key:  { type: flow.input-string, config: { key: key, default: a } }
                  too:  { type: flow.input-string, config: { key: too, default: b } }
                  one:  { type: s3.at, config: { bucket: lake, key: "${key}" } }
                  gone: { type: s3.delete, in: one }
                  two:  { type: s3.at, config: { bucket: lake, key: "${too}" } }
                  also: { type: s3.delete, in: two }
                """,
            "delete-one", STORE + """
                steps:
                  where: { type: flow.input-list, config: { key: where, default: [] } }
                  keys:  { type: flow.each, in: where }
                  place: { type: s3.under, in: keys, config: { bucket: lake, path: "{}" } }
                  gone:  { type: s3.delete, in: place }
                """,
            "delete-and-tell", STORE + """
                steps:
                  one:  { type: s3.at, config: { bucket: lake, key: e } }
                  gone: { type: s3.delete, in: one }
                  told: { type: flow.text, config: { text: done } }
                  r1:   { type: flow.collect, in: told, config: { name: told } }
                """
        );
        try (var fake = new FakeS3(); var client = fake.builder().build()) {
            for (var key : List.of("a", "b", "c", "d", "e", "kept"))
                fake.bucket("lake").put(key, new byte[1]);
            var code = written("clean", STORE + """
                steps:
                  day:   { type: flow.input-string, config: { key: day, default: b } }
                  some:  { type: flows.delete, config: { too: "${day}" } }
                  list:  { type: flow.list, config: { items: [c, d] } }
                  more:  { type: flows.delete-one, in: list }
                  other: { type: flows.delete-and-tell }
                """, flows);
            assertEquals(Map.of(), this.run(code, new Class<?>[] {S3Client.class, String.class}, client, "b"));
            assertEquals(1, fake.bucket("lake").size(), code.text());
        }
    }

    /* As if only the application had the steps of dflib */
    @Test
    void aBooleanIsAnArgument() throws Exception
    {
        var flows = Map.of("read", """
            steps:
              every:  { type: flow.input-boolean, config: { key: every, default: true } }
              text:   { type: flow.text, config: { text: "<p>one</p><p>two</p>" } }
              file:   { type: commons.open-text, in: text }
              page:   { type: crawl.parse, in: file }
              found:  { type: crawl.extract, in: page, config: { fields: [{ name: words, select: p, all: "${every}" }] } }
              told:   { type: flow.text, config: { text: "every ${every}" } }
              r1:     { type: flow.collect, in: found, config: { name: found } }
              r2:     { type: flow.collect, in: told, config: { name: told } }
            """, "kept-if", """
            steps:
              is:   { type: flow.input-boolean, config: { key: is } }
              text: { type: flow.text, config: { text: kept } }
              kept: { type: flow.interrupt-if, in: [text, is], config: { when: false } }
              else: { type: flow.or-else, in: kept, config: { value: left out } }
              r:    { type: flow.collect, in: else, config: { name: kept } }
            """);
        var yaml = """
            steps:
              every:  { type: flow.input-boolean, config: { key: every } }
              list:   { type: flow.list, config: { items: [true, false] } }
              any:    { type: flow.each, in: list }
              one:    { type: flows.read, config: { every: "${every}" } }
              two:    { type: flows.kept-if, in: any }
              three:  { type: flows.read, config: { every: false } }
              r1: { type: flow.collect, in: one.found, config: { name: one } }
              r2: { type: flow.collect-all, in: two, config: { name: two } }
              r3: { type: flow.collect, in: three.told, config: { name: three } }
              r4: { type: flow.collect, in: every, config: { name: every } }
            """;
        for (var every : List.of(true, false))
            this.assertGivesTheSame(yaml, flows, Map.of("every", every.toString()), new Class<?>[] {Boolean.class}, every);
    }

    /* An argument, as an input is, whose value main gives */
    @Test
    void variablesAreArguments() throws Exception
    {
        var flows = Map.of("inner", """
            steps:
              text: { type: flow.text, config: { text: "in ${flow.title} at ${now.time}" } }
              out:  { type: flow.collect, in: text, config: { name: out } }
            """);
        var yaml = """
            steps:
              now:   { type: flow.input-string, config: { key: now, default: soon } }
              date:  { type: flow.date, config: { date: "${now.date}" } }
              text:  { type: flow.text, config: { text: "${now}: ${flow.name} of ${now.date}, ${app.rate}, ${acme.quarter}" } }
              used:  { type: flows.inner }
              r1: { type: flow.collect, in: date, config: { name: date } }
              r2: { type: flow.collect, in: text, config: { name: text } }
              r3: { type: flow.collect, in: used, config: { name: used } }
            """;
        var known = new RunContext(Optional.of("f1"), Optional.empty(), Optional.of("The \"orders\""), ZonedDateTime.parse("2027-01-06T08:30:00+01:00[Europe/Paris]"));
        var types = new FlowTypes(FlowModule.all(), List.of(new Rate(), new Quarter())).with(Map.of("inner", FlowDefinition.ofYaml(flows.get("inner"))));
        var checked = types.check(FlowDefinition.ofYaml(yaml));
        var code = written(checked.toJava("orders-of-the-day", _ -> false, known));

        var run = checked.forRun(Map.of(), known.named("orders-of-the-day"));
        var ofFlow = Flow.createPipeline(run.build()).run(run.input());
        var ofJava = this.run(code, new Class<?>[] {String.class, LocalDate.class, String.class, BigDecimal.class, String.class, String.class, String.class},
            "soon", LocalDate.parse("2027-01-06"), "orders-of-the-day", new BigDecimal("1.5"), "2027-Q1", "The \"orders\"", "08-30-00");
        assertEquals(List.of("date", "text", "used").stream().map(name -> json(ofFlow.get(name))).toList(), List.copyOf(ofJava.values()));

        assertTrue(code.text().contains("var now = ZonedDateTime.now();"), code.text());
        assertTrue(code.text().contains("of(\"soon\", now.toLocalDate(), \"orders-of-the-day\", new BigDecimal(\"1.5\"), \"2026-Q4\", \"The \\\"orders\\\"\", now.format(DateTimeFormatter.ofPattern(\"HH-mm-ss\")))"), code.text());
        try (var loader = new URLClassLoader(new URL[] {this.dir.resolve("classes").toUri().toURL()}, this.getClass().getClassLoader())) {
            loader.loadClass(code.className()).getMethod("main", String[].class).invoke(null, (Object) new String[0]);
        }
    }

    /* The class has no application to give it one: each time it runs is another run */
    @Test
    void aRunOfTheClassHasAnIdOfItsOwn() throws Exception
    {
        var text = "steps: { text: { type: flow.text, config: { text: '%s' } }, kept: { type: flow.collect, in: text, config: { name: text } } }";
        var types = new FlowTypes(FlowModule.all());
        var id = written(types.check(FlowDefinition.ofYaml(text.formatted("${run.uid}"))).toJava("id", _ -> false)).text();
        assertTrue(id.contains("of(UUID.randomUUID().toString())"), id);
        assertFalse(id.contains("var now"), id);

        var code = written(types.check(FlowDefinition.ofYaml(text.formatted("${run.uid} ${run.started-at} ${now.instant}"))).toJava("times", _ -> false));
        var instant = "now.toInstant().truncatedTo(ChronoUnit.SECONDS).toString()";
        assertTrue(code.text().contains("of(UUID.randomUUID().toString(), " + instant + ", " + instant + ")"), code.text());
        assertEquals(List.of("\"a b c\""), List.copyOf(this.run(code, new Class<?>[] {String.class, String.class, String.class}, "a", "b", "c").values()));
    }

    private static JavaCode withoutDflib(String yaml, Map<String, String> flows)
    {
        return typesOf(flows).check(FlowDefinition.ofYaml(yaml)).toJava("some", type -> type.getPackageName().startsWith("com.noleme.flow.connect.dflib"));
    }

    @Test
    void stepsThatNoLibraryHasAreComments() throws Exception
    {
        var code = written(withoutDflib(STORE + """
            steps:
              day:    { type: flow.input-string, config: { key: day, default: a } }
              text:   { type: flow.text, config: { text: "id\\n${day}" } }
              json:   { type: commons.to-json, in: text }
              title:  { type: flow.text, config: { text: Only for the table } }
              open:   { type: commons.open-text, in: text }
              table:  { type: dflib.read-csv, in: open }
              both:   { type: flow.pair, in: [table, title], config: { value: table, other: title } }
              look:   { type: flow.sample, in: both, config: { name: table } }
              file:   { type: dflib.write-csv, in: table }
              at:     { type: s3.at, config: { bucket: lake, key: a.csv } }
              saved:  { type: s3.write, in: [file, at] }
              r1:     { type: flow.collect, in: table, config: { name: table } }
              r2:     { type: flow.collect, in: json, config: { name: json } }
            """, Map.of()));
        var text = code.text();
        /* Only a comment needs the connection */
        assertTrue(text.contains("public static Results of(String day)"), text);
        /* A step that isn't of flow may have an effect: it stays, even if only comments need it */
        assertTrue(text.contains("record Results(Node at, Recipient<byte[]> json)"), text);
        assertTrue(text.contains("// These steps only work in the application that this code was exported from"), text);
        assertTrue(text.contains("// var table = open.pipe(new DflibReadCsv("), text);
        assertTrue(text.contains("Only for the table"), text);
        assertTrue(text.lines().filter(line -> line.contains("Dflib") || line.contains("S3WriteObject") || line.contains("Only for")).allMatch(line -> line.strip().startsWith("//")), text);
        assertEquals(Set.of("json"), this.run(code, new Class<?>[] {String.class}, "a").keySet());
    }

    @Test
    void aFlowThatIsAStepKeepsWhatALibraryHas() throws Exception
    {
        var flows = Map.of(
            "partly", """
                steps:
                  text:  { type: flow.text, config: { text: hello } }
                  json:  { type: commons.to-json, in: text }
                  open:  { type: commons.open-text, in: text }
                  table: { type: dflib.read-csv, in: open }
                  r1:    { type: flow.collect, in: json, config: { name: json } }
                  r2:    { type: flow.collect, in: table, config: { name: table } }
                """,
            "wholly", """
                steps:
                  size:  { type: flow.input-string, config: { key: size, default: a } }
                  items: { type: flow.list, config: { items: [{ a: 1 }] } }
                  table: { type: dflib.table, in: items }
                  r1:    { type: flow.collect, in: table, config: { name: table } }
                """
        );
        var code = written(withoutDflib("""
            steps:
              one:   { type: flows.partly }
              two:   { type: flows.wholly }
              size:  { type: flow.sample, in: one.table, config: { name: table } }
              other: { type: flow.sample, in: two, config: { name: table } }
              r1:    { type: flow.collect, in: one.json, config: { name: json } }
            """, flows));
        assertEquals(Map.of("json", "\"ImhlbGxvIg==\""), this.run(code, new Class<?>[0]), code.text());
        assertTrue(code.text().contains("// two: flows.wholly"), code.text());
        assertFalse(code.text().contains("wholly("), code.text());

        var refused = assertInstanceOf(JavaCode.Refused.class, withoutDflib(flows.get("wholly"), Map.of()));
        assertEquals(List.of("only has steps that work in this application, so there is no Java to export"), refused.problems().stream().map(Problem::message).toList());
    }

    @Test
    void whatItCantWriteIsTold()
    {
        var types = TYPES.with(Map.of(
            "greet", FlowDefinition.ofYaml("""
                steps:
                  text: { type: flow.text, config: { text: hello } }
                  r1:   { type: flow.collect, in: text, config: { name: text } }
                """),
            "stopped", FlowDefinition.ofYaml("""
                steps:
                  text: { type: flow.text, config: { text: hello } }
                  when: { type: flow.input-choice, config: { key: when, choices: ["true", "false"], default: "true" } }
                  is:   { type: flow.field, in: text, config: { field: value } }
                  kept: { type: flow.interrupt-if, in: [text, is], config: { when: "${when}" } }
                  r1:   { type: flow.collect, in: kept, config: { name: text } }
                """)
        ));
        var refused = assertInstanceOf(JavaCode.Refused.class, types.check(FlowDefinition.ofYaml("""
            steps:
              name:   { type: flow.input-string, config: { key: name, default: a } }
              hello:  { type: flows.greet, inside: { text: { config: { text: "${name}" } } } }
              stopped: { type: flows.stopped }
            """)).toJava("some"));
        assertEquals(List.of(
            "hello changes flows.greet with ${name}, which can't be written in Java yet",
            "stopped its flow has a problem: kept: names an input in when, which can't be written in Java yet"
        ), refused.problems().stream().map(problem -> problem.step().orElseThrow() + " " + problem.message()).toList());

        /* What a setting is made with isn't known before a run */
        var awaited = assertInstanceOf(JavaCode.Refused.class, TYPES.check(FlowDefinition.ofYaml("""
            steps:
              name: { type: flow.input-string, config: { key: name } }
              text: { type: flow.text, config: { text: "${name}.csv" } }
              r1:   { type: flow.collect, in: text, config: { name: text } }
            """)).toJava("some"));
        assertEquals(List.of("has ${name}, whose value is only known when the flow runs. To write it in Java, give that input a default or an example"), awaited.problems().stream().map(Problem::message).toList());

        /* As for a run, what is wrong with the flow comes first */
        var wrong = assertInstanceOf(JavaCode.Refused.class, TYPES.check(FlowDefinition.ofYaml("steps: { a: { type: commons.gzip } }")).toJava("some"));
        assertEquals(List.of(Optional.of("a")), wrong.problems().stream().map(Problem::step).toList());
        assertInstanceOf(JavaCode.Refused.class, TYPES.check(FlowDefinition.ofYaml("")).toJava("some"));
        assertInstanceOf(JavaCode.Refused.class, TYPES.check(FlowDefinition.ofYaml("steps: { a: { type: flow.input-string, config: { key: a, default: b } } }")).toJava("some"));
    }

    /**
     * @param given what the run of the flow is given
     * @param arguments the same, for the method of the Java
     */
    private void assertGivesTheSame(String yaml, Map<String, String> flows, Map<String, String> given, Class<?>[] types, Object... arguments) throws Exception
    {
        var flow = typesOf(flows).check(FlowDefinition.ofYaml(yaml)).forRun(given);
        var ofFlow = Flow.createPipeline(flow.build()).run(flow.input());
        var code = written("same", yaml, flows);
        var ofJava = List.copyOf(this.run(code, types, arguments).entrySet());
        var names = List.copyOf(flow.results().keySet());
        assertEquals(names.size(), ofJava.size());
        for (int i = 0; i < names.size(); i++)
            assertEquals(json(ofFlow.get(names.get(i))), ofJava.get(i).getValue(), names.get(i) + " of\n" + code.text());
    }

    private static FlowTypes typesOf(Map<String, String> flows)
    {
        return TYPES.with(flows.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, one -> FlowDefinition.ofYaml(one.getValue()))));
    }

    private static JavaCode.Written written(String name, String yaml)
    {
        return written(name, yaml, Map.of());
    }

    /** @param flows those that its steps can be, by name */
    private static JavaCode.Written written(String name, String yaml, Map<String, String> flows)
    {
        return written(typesOf(flows).check(FlowDefinition.ofYaml(yaml)).toJava(name));
    }

    private static JavaCode.Written written(JavaCode code)
    {
        return switch (code) {
            case JavaCode.Written written -> written;
            case JavaCode.Refused(var problems) -> throw new AssertionError("can't be written: " + problems);
        };
    }

    /** What a run of its nodes gives, as JSON, by the name of the component of its results. */
    private Map<String, String> run(JavaCode.Written code, Class<?>[] types, Object... arguments) throws Exception
    {
        try (var loader = new URLClassLoader(new URL[] {this.compile(List.of(code)).toUri().toURL()}, this.getClass().getClassLoader())) {
            var results = (Record) loader.loadClass(code.className()).getMethod("of", types).invoke(null, arguments);
            var nodes = new LinkedHashMap<String, Node>();
            for (var component : results.getClass().getRecordComponents())
                nodes.put(component.getName(), (Node) component.getAccessor().invoke(results));
            Output output = Flow.createPipeline(nodes.values().toArray(Node[]::new)).run();
            var given = new LinkedHashMap<String, String>();
            nodes.forEach((name, node) -> {
                if (node instanceof Recipient<?> recipient)
                    given.put(name, json(output.get(recipient)));
            });
            return given;
        }
    }

    /** @return where the classes are */
    private Path compile(Collection<JavaCode.Written> codes) throws Exception
    {
        var sources = Files.createDirectories(this.dir.resolve("sources"));
        var classes = Files.createDirectories(this.dir.resolve("classes"));
        for (var code : codes)
            Files.writeString(sources.resolve(code.className() + ".java"), code.text());
        var compiler = ToolProvider.getSystemJavaCompiler();
        var problems = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(problems, null, StandardCharsets.UTF_8)) {
            var path = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
            var units = files.getJavaFileObjectsFromPaths(codes.stream().map(code -> sources.resolve(code.className() + ".java")).toList());
            boolean isCompiled = compiler.getTask(null, files, problems, List.of("-proc:none", "-d", classes.toString(), "-classpath", path), null, units).call();
            assertTrue(isCompiled, () -> problems.getDiagnostics().stream().map(Object::toString).collect(Collectors.joining("\n")));
        }
        return classes;
    }

    private static String json(Object value)
    {
        return Items.rows(value).map(rows -> Items.json(rows.all())).orElseGet(() -> Items.json(value)).toString();
    }

    private static byte[] gzip(String text) throws Exception
    {
        var bytes = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(bytes)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static final class Rate implements VariableProvider
    {
        @Override
        public String name()
        {
            return "app.rate";
        }

        @Override
        public String description()
        {
            return "Of the application";
        }

        @Override
        public Object example()
        {
            return new BigDecimal("1.5");
        }

        @Override
        public Optional<?> valueFor(RunContext run)
        {
            return Optional.of(new BigDecimal("1.5"));
        }
    }
}
