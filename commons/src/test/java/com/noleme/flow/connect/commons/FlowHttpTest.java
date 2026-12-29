package com.noleme.flow.connect.commons;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowHttp.HttpStatusException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowHttpTest
{
    private final HttpClient client = HttpClient.newHttpClient();
    private final Opened opened = new Opened();
    private FakeWeb web;

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
    }

    @AfterEach
    void stop()
    {
        this.client.shutdownNow();
        this.web.close();
    }

    @ParameterizedTest @EnumSource
    void manyPagesAtOnce(Runner runner) throws Exception
    {
        var uris = IntStream.range(0, 200).mapToObj(i -> this.web.put("/" + i, "page " + i)).toList();
        var each = Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(16);
        var opened = each.open(this.opened.counting(FlowHttp.get(this.client))).pipe(in -> new String(in.readAllBytes()));
        var read = each.pipe(FlowHttp.getBytes(this.client)).pipe(String::new);
        var pages = opened.join(read, List::of).accumulate((Collection<List<String>> all) -> List.copyOf(all)).collect();

        assertEquals(IntStream.range(0, 200).mapToObj(i -> List.of("page " + i, "page " + i)).toList(), runner.run(pages).get(pages));
        assertEquals(200, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void sendsARequest(Runner runner) throws Exception
    {
        var request = HttpRequest.newBuilder(this.web.put("/orders", FakeWeb.page(201, "created")))
            .header("X-Token", "abc")
            .POST(HttpRequest.BodyPublishers.ofString("order"))
            .build()
        ;
        var response = Flow.from(() -> request).open(FlowHttp.send(this.client)).pipe(InputStream::readAllBytes).collect();
        assertArrayEquals("created".getBytes(), runner.run(response).get(response));

        var received = this.web.requests().getFirst();
        assertEquals("POST", received.method());
        assertEquals("order", received.body());
        assertEquals(List.of("abc"), received.headers().get("X-token"));
    }

    @Test
    void anEmptyResponse() throws Exception
    {
        assertArrayEquals(new byte[0], FlowHttp.getBytes(this.client).transform(this.web.put("/", FakeWeb.page(204, ""))));
    }

    @ParameterizedTest @EnumSource
    void whatIsNotASuccess(Runner runner)
    {
        for (int status : List.of(301, 304, 404, 500, 503))
        {
            var uri = this.web.put("/a%20page", FakeWeb.page(status, status == 304 ? "" : "sorry"));
            var failure = assertThrows(RunException.class, () -> runner.run(Flow.from(() -> uri).open(this.opened.counting(FlowHttp.get(this.client)))));
            assertEquals(status, assertInstanceOf(HttpStatusException.class, failure.getCause()).status());
            assertEquals("GET " + uri + " returned " + status + ": " + (status == 304 ? "" : "sorry"), failure.getCause().getMessage());
        }
        assertEquals(0, this.opened.total());
    }

    /* A link can come from the answer of a server */
    @Test
    void whatIsUnderAnAddressStaysThere() throws Exception
    {
        var within = FlowHttp.within(URI.create("https://partner.example/api"));
        assertEquals("https://partner.example/api/products?page=2", within.transform("products?page=2").toString());
        assertEquals("https://partner.example/api/products", within.transform("https://partner.example/api/products").toString());
        for (var link : List.of(
            "/admin", "../admin", "a/../../admin", "%2e%2e/admin", "/api-of-others/x", "//evil.example/api/x", "https://evil.example/api/x", "bad%00link", "mailto:a@b.c",
            "http://partner.example/api/x", "https://partner.example:8443/api/x", "https://partner.example@evil.example/api/x", "https://me@partner.example/api/x", "file:///api/x"
        ))
            assertThrows(IOException.class, () -> within.transform(link), link);
        assertEquals("'/admin' isn't under https://partner.example/api/", assertThrows(IOException.class, () -> within.transform("/admin")).getMessage());
    }

    @Test
    void credentialsAreNotShown()
    {
        var uri = URI.create("http://bob:hunter2@127.0.0.1:" + this.web.port() + "/a?key=secret#there");
        for (var actor : List.of(FlowHttp.get(this.client), FlowHttp.getBytes(this.client)))
        {
            var failure = assertThrows(HttpStatusException.class, () -> actor.transform(uri));
            assertEquals("GET " + this.web.uri("/a") + " returned 404: nothing here", failure.getMessage());
        }
    }

    /* What tells what went wrong is the status, whatever happens to the page that comes with it */
    @Test
    void anErrorThatIsCut()
    {
        var uri = this.web.put("/", FakeWeb.cut(503, "over"));
        var failure = assertThrows(HttpStatusException.class, () -> FlowHttp.get(this.client).transform(uri));
        assertEquals(503, failure.status());
        assertTrue(failure.getMessage().startsWith("GET " + uri + " returned 503: ("), failure.getMessage());
    }

    @Test
    void aLongErrorIsNotReadToItsEnd() throws Exception
    {
        var closed = new CountDownLatch(1);
        var uri = this.web.put("/", exchange -> {
            exchange.sendResponseHeaders(500, 0);
            try {
                while (true)
                    exchange.getResponseBody().write("sorry".repeat(1_000).getBytes());
            }
            finally {
                closed.countDown();
            }
        });
        var failure = assertThrows(HttpStatusException.class, () -> FlowHttp.get(this.client).transform(uri));
        assertEquals("GET " + uri + " returned 500: " + "sorry".repeat(100), failure.getMessage());
        /* Nothing else holds the connection */
        closed.await();
    }

    @ParameterizedTest @EnumSource
    void aConnectionThatDrops(Runner runner) throws Exception
    {
        var uri = this.web.put("/", FakeWeb.cut(200, "half"));
        var opened = Flow.from(() -> uri).open(this.opened.counting(FlowHttp.get(this.client))).pipe(InputStream::readAllBytes).collect();
        var read = Flow.from(() -> uri).pipe(FlowHttp.getBytes(this.client)).collect();
        assertInstanceOf(IOException.class, assertThrows(RunException.class, () -> runner.run(opened)).getCause());
        assertInstanceOf(IOException.class, assertThrows(RunException.class, () -> runner.run(read)).getCause());

        this.web.put("/", "whole");
        var output = runner.run(opened, read);
        assertEquals("whole", new String(output.get(opened)));
        assertEquals("whole", new String(output.get(read)));
        assertEquals(2, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @Test
    void aServerThatNeverAnswersIsLeft()
    {
        var never = new CountDownLatch(1);
        var uri = this.web.put("/", _ -> {
            try {
                never.await();
            }
            catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        });
        var brief = new HttpProperties(Duration.ofMillis(200), 500);
        for (var actor : List.of(FlowHttp.get(this.client, brief), FlowHttp.getBytes(this.client, brief)))
            assertThrows(HttpTimeoutException.class, () -> assertTimeoutPreemptively(Duration.ofSeconds(20), () -> actor.transform(uri)));
        never.countDown();
        assertThrows(IllegalArgumentException.class, () -> new HttpProperties(Duration.ZERO, 500));
    }

    /* The JDK's client waits as long as a server does, but not once the run is over */
    @ParameterizedTest @EnumSource(names = {"PARALLEL", "SHUFFLED"})
    void aRunThatFailsLeavesAServerThatStalls(Runner runner)
    {
        var stalled = new CountDownLatch(1);
        var never = new CountDownLatch(1);
        var uri = this.web.put("/", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write(new byte[10]);
            exchange.getResponseBody().flush();
            stalled.countDown();
            try {
                never.await();
            }
            catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        });
        var waiting = Flow.from(() -> uri).open(this.opened.counting(FlowHttp.get(this.client))).pipe(InputStream::readAllBytes);
        var failing = Flow.from(() -> {
            stalled.await();
            throw new IOException("refused");
        });
        assertEquals("refused", assertThrows(RunException.class, () -> runner.run(waiting, failing)).getCause().getMessage());
        assertFalse(Thread.interrupted());
        assertEquals(0, this.opened.stillOpen());
        never.countDown();
    }
}
