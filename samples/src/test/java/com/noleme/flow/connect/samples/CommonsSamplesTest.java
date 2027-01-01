package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.io.input.Input;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPInputStream;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static com.noleme.flow.connect.samples.Orders.C;
import static com.noleme.flow.connect.samples.Orders.TOTALS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommonsSamplesTest
{
    private final HttpClient client = HttpClient.newHttpClient();
    private FakeWeb web;
    @TempDir
    private Path dir;

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
    }

    @AfterEach
    void stop()
    {
        this.web.close();
        this.client.close();
    }

    @ParameterizedTest @EnumSource
    void fileToFile(Runner runner) throws Exception
    {
        var orders = Files.write(this.dir.resolve("orders.json.gz"), Orders.gzip(A, B, C));
        var target = CommonsSamples.fileToFile(orders, this.dir.resolve("a/new/one/totals.json"));
        assertEquals("{\"ada\":3500,\"bob\":200}", Files.readString(runner.run(target).get(target)));
        assertEquals(1, Files.list(this.dir.resolve("a/new/one")).count());
    }

    @ParameterizedTest @EnumSource
    void wordCount(Runner runner) throws Exception
    {
        var counts = CommonsSamples.wordCount(Files.writeString(this.dir.resolve("text"), "To be, or not\n\nto bé"));
        assertEquals(Map.of("to", 2L, "be", 1L, "bé", 1L, "or", 1L, "not", 1L), runner.run(counts).get(counts));
    }

    @ParameterizedTest @ValueSource(strings = {"../x", "a/../../x", "/etc/x"})
    void aNameThatLeadsOutIsRefused(String name) throws Exception
    {
        assertThrows(IOException.class, () -> FlowFile.within(this.dir).transform(name));
        assertEquals(this.dir.resolve("b"), FlowFile.within(this.dir).transform("a/../b"));
        assertEquals(Path.of("out/b"), FlowFile.within(Path.of("out")).transform("b"));
    }

    @ParameterizedTest @EnumSource
    void valueByValue(Runner runner) throws Exception
    {
        for (var content : List.of(Orders.lines(A, B, C), Orders.json(List.of(A, B, C))))
        {
            var file = Files.write(this.dir.resolve("orders.json"), content);
            for (var totals : List.of(CommonsSamples.valueByValue(file), CommonsSamples.largerThanMemory(file)))
                assertEquals(TOTALS, runner.run(totals).get(totals));
        }
    }

    @ParameterizedTest @EnumSource
    void largeFile(Runner runner) throws Exception
    {
        /* 4 MB, so several chunks */
        int times = 4 * 1024 * 1024 / Orders.lines(A, B, C).length;
        var file = Files.newOutputStream(this.dir.resolve("large.jsonl"));
        try (file) {
            for (int i = 0; i < times; i++)
                file.write(Orders.lines(A, B, C));
        }
        var totals = CommonsSamples.largeFile(this.dir.resolve("large.jsonl"));
        var expected = new HashMap<String, Long>();
        TOTALS.forEach((customer, amount) -> expected.put(customer, amount * times));
        assertEquals(expected, runner.run(totals).get(totals));
    }

    @ParameterizedTest @EnumSource
    void directory(Runner runner) throws Exception
    {
        Files.createDirectories(this.dir.resolve("sub/sub"));
        Files.write(this.dir.resolve("a.json.gz"), Orders.gzip(A));
        Files.write(this.dir.resolve("sub/b.json.gz"), Orders.gzip(B));
        Files.write(this.dir.resolve("sub/sub/c.json.gz"), Orders.gzip(C));
        Files.write(this.dir.resolve("sub/d.txt"), new byte[1]);
        var totals = CommonsSamples.directory(this.dir);
        assertEquals(TOTALS, runner.run(totals).get(totals));
    }

    @ParameterizedTest @EnumSource
    void convertEach(Runner runner) throws Exception
    {
        Files.writeString(this.dir.resolve("a.csv"), "id,customer,amount,at\n1,ada,1500,2026-12-23T08:10:00Z\n");
        Files.writeString(this.dir.resolve("b.csv"), "id,customer,amount,at\n2,bob,200,2026-12-23T08:50:00Z\n");
        var files = CommonsSamples.convertEach(this.dir, this.dir.resolve("json"));
        assertEquals(List.of(this.dir.resolve("json/a.json"), this.dir.resolve("json/b.json")), List.copyOf(runner.run(files).get(files)));
        assertEquals(new String(Orders.json(List.of(B))), Files.readString(this.dir.resolve("json/b.json")));
    }

    @ParameterizedTest @EnumSource
    void streamToFile(Runner runner) throws Exception
    {
        var file = CommonsSamples.streamToFile(Files.write(this.dir.resolve("orders.json"), Orders.lines(A, B, C)), this.dir.resolve("large.gz"));
        try (var in = new GZIPInputStream(Files.newInputStream(runner.run(file).get(file)))) {
            assertEquals(List.of("1,1500", "3,2000"), new String(in.readAllBytes()).lines().sorted().toList());
        }
    }

    @ParameterizedTest @EnumSource
    void aFailedRunLeavesThePreviousFile(Runner runner) throws Exception
    {
        var target = Files.writeString(this.dir.resolve("large.gz"), "previous");
        var orders = Files.writeString(this.dir.resolve("orders.json"), new String(Orders.lines(A, C)) + "\nnot json");
        assertThrows(RunException.class, () -> runner.run(CommonsSamples.streamToFile(orders, target)));
        assertEquals("previous", Files.readString(target));
        assertEquals(2, Files.list(this.dir).count());
    }

    @ParameterizedTest @EnumSource
    void refusedLines(Runner runner) throws Exception
    {
        var orders = Files.writeString(this.dir.resolve("orders.json"), new String(Orders.lines(A, B)) + "\n{oops\n" + new String(Orders.lines(C)));
        var refused = this.dir.resolve("refused");
        var totals = CommonsSamples.refusedLines(orders, refused);
        assertEquals(TOTALS, runner.run(totals).get(totals));
        assertTrue(Files.readString(refused).startsWith("{oops\n# "), Files.readString(refused));
        assertEquals(2, Files.list(this.dir).count());
    }

    @ParameterizedTest @EnumSource
    void paginatedApi(Runner runner) throws Exception
    {
        this.web.put("/3", Orders.json(new CommonsSamples.Page(List.of(C), Optional.empty())));
        this.web.put("/2", Orders.json(new CommonsSamples.Page(List.of(), Optional.of(this.web.uri("/3")))));
        this.web.put("/1", Orders.json(new CommonsSamples.Page(List.of(A, B), Optional.of(this.web.uri("/2")))));
        var totals = CommonsSamples.paginatedApi(this.client, this.web.uri("/1"));
        assertEquals(TOTALS, runner.run(totals).get(totals));
    }

    @ParameterizedTest @EnumSource
    void downloads(Runner runner) throws Exception
    {
        var uris = List.of(this.web.put("/a", "a".getBytes()), this.web.uri("/missing"), this.web.put("/b", "b".getBytes()));
        var files = CommonsSamples.downloads(this.client, uris, this.dir);
        assertEquals(List.of(this.dir.resolve("a"), this.dir.resolve("b")), List.copyOf(runner.run(files).get(files)));
        assertEquals(2, Files.list(this.dir).count());
    }

    @ParameterizedTest @EnumSource
    void goneOnly(Runner runner) throws Exception
    {
        var there = this.web.put("/1", Orders.json(A));
        var orders = CommonsSamples.goneOnly(this.client, List.of(there, this.web.uri("/2")));
        assertEquals(List.of(A), List.copyOf(runner.run(orders).get(orders)));

        /* Nothing listens there */
        var down = CommonsSamples.goneOnly(this.client, List.of(there, java.net.URI.create("http://127.0.0.1:1/")));
        assertThrows(RunException.class, () -> runner.run(down));
    }

    @ParameterizedTest @EnumSource
    void linked(Runner runner) throws Exception
    {
        this.web.put("/api/orders/1", Orders.json(A));
        var order = CommonsSamples.linked(this.client, this.web.uri("/api"), "orders/1");
        assertEquals(A, runner.run(order).get(order));
        assertThrows(RunException.class, () -> runner.run(CommonsSamples.linked(this.client, this.web.uri("/api"), "/admin")));
        assertEquals(1, this.web.requests().size());
    }

    @ParameterizedTest @EnumSource
    void authenticated(Runner runner) throws Exception
    {
        var orders = CommonsSamples.authenticated(this.client, this.web.put("/orders", Orders.json(List.of(A))));
        assertEquals(A, runner.run(Input.of("token", "abc"), orders).get(orders)[0]);
        assertEquals(List.of("Bearer abc"), this.web.requests().getFirst().headers().get("Authorization"));

        var missing = CommonsSamples.authenticated(this.client, this.web.uri("/nowhere?key=secret"));
        var failure = assertThrows(RunException.class, () -> runner.run(Input.of("token", "abc"), missing));
        assertEquals("GET " + this.web.uri("/nowhere") + " returned 404: nothing here", failure.getCause().getMessage());
    }

    @ParameterizedTest @EnumSource
    void configured(Runner runner) throws Exception
    {
        var configuration = Files.writeString(this.dir.resolve("rates.yml"), "rates:\n  ada: 0.5\n");
        var total = CommonsSamples.configured(configuration, Files.write(this.dir.resolve("orders.json"), Orders.lines(A, B, C)));
        assertEquals(1_950.0, runner.run(total).get(total));
    }

    @ParameterizedTest @EnumSource
    void shared(Runner runner) throws Exception
    {
        var totals = CommonsSamples.shared(Files.write(this.dir.resolve("a"), Orders.gzip(A, B)), this.client, this.web.put("/today", Orders.gzip(C)));
        assertEquals(TOTALS, runner.run(totals).get(totals));
    }

    @ParameterizedTest @EnumSource
    void webPages(Runner runner) throws Exception
    {
        var pages = List.of(this.web.put("/1", "<h1>One</h1><p>x<h2>Two".getBytes()), this.web.put("/2", "<h1>Three".getBytes()));
        var titles = CommonsSamples.webPages(this.client, pages);
        assertEquals(List.of("One", "Two", "Three"), runner.run(titles).get(titles));
    }

    @ParameterizedTest @EnumSource
    void hourly(Runner runner) throws Exception
    {
        runner.run(CommonsSamples.hourly(Files.write(this.dir.resolve("orders.json"), Orders.lines(A, B, C)), this.dir.resolve("hours")));
        assertEquals("{\"ada\":1500,\"bob\":200}", Files.readString(this.dir.resolve("hours/2026-12-23T080000Z.json")));
        assertEquals("{\"ada\":2000}", Files.readString(this.dir.resolve("hours/2026-12-23T090000Z.json")));
    }

    @ParameterizedTest @EnumSource
    void batches(Runner runner) throws Exception
    {
        var text = String.join("\n", java.util.stream.IntStream.range(0, 250).mapToObj(Integer::toString).toList());
        var requests = CommonsSamples.batches(Files.writeString(this.dir.resolve("orders"), text), this.client, this.web.put("/api", "ok".getBytes()));
        assertEquals(3, runner.run(requests).get(requests));
        assertEquals(List.of(50L, 100L, 100L), this.web.requests().stream().map(request -> request.body().lines().count()).sorted().toList());
    }

    @ParameterizedTest @EnumSource
    void concurrentAppendsAreNotMixedUp(Runner runner) throws Exception
    {
        var file = Flow.open(() -> new PendingFile(this.dir.resolve("all")));
        var written = Flow.stream(() -> new com.noleme.flow.connect.commons.generator.IterableGenerator<>(java.util.stream.IntStream.range(0, 2_000).boxed().toList())).setMaxParallelism(16)
            .pipe(i -> ("" + i % 10).repeat(200).concat("\n").getBytes())
            .join(file, (line, out) -> out.append(line))
            .accumulate(java.util.Collection::size)
        ;
        var path = file.waitFor(written).pipe(PendingFile::commit).collect();
        var lines = Files.readAllLines(runner.run(path).get(path));
        assertEquals(2_000, lines.size());
        assertTrue(lines.stream().allMatch(line -> line.length() == 200 && line.chars().distinct().count() == 1));
    }
}
