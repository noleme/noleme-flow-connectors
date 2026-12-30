package com.noleme.flow.connect.commons;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Sink;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowHttp.HttpStatusException;
import com.noleme.flow.connect.commons.HttpApi.Header;
import com.noleme.flow.connect.commons.internal.EndAtTimeout;
import com.noleme.flow.connect.commons.slice.HttpCountPages;
import com.noleme.flow.connect.commons.slice.HttpFollowPages;
import com.noleme.flow.connect.commons.step.CommonsJsonValues;
import com.noleme.flow.connect.commons.step.HttpGet;
import com.noleme.flow.connect.commons.step.HttpGet.OnTimeout;
import com.noleme.flow.connect.commons.step.HttpGetEach;
import com.noleme.flow.connect.commons.step.HttpSend;
import com.noleme.flow.connect.commons.step.HttpSend.Body;
import com.noleme.flow.connect.commons.step.HttpSend.Method;
import com.noleme.flow.connect.module.settings.Secret;
import com.noleme.flow.slice.Slice;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpStepsTest
{
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    /* What the server answers, by path and query */
    private final Map<String, String> answers = new LinkedHashMap<>();
    private HttpServer server;
    private HttpSession api;

    @BeforeEach
    void start() throws IOException
    {
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.server.createContext("/", this::answer);
        this.server.start();
        this.api = new HttpSession(HttpClient.newHttpClient(), Optional.of(URI.create("http://localhost:" + this.server.getAddress().getPort() + "/v1/")), Map.of("X-Version", "2"), Duration.ofSeconds(20));
    }

    @AfterEach
    void stop()
    {
        this.api.close();
        this.server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException
    {
        var sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        var headers = exchange.getRequestHeaders();
        var path = exchange.getRequestURI().toString().substring("/v1/".length());
        this.asked.add(String.join(" ", exchange.getRequestMethod(), path, headers.getFirst("Content-Type") + "", headers.getFirst("Idempotency-Key") + "", headers.getFirst("X-Version"), sent).strip());
        if (path.startsWith("linked"))
            exchange.getResponseHeaders().add("Link", path.endsWith("2") ? "</v1/linked>; rel=\"prev\"" : "</v1/linked>; rel=\"first\", <?page=2>; title=\"a\"; rel=\"next last\"");
        var answer = this.answers.getOrDefault(path, "{}").getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(path.equals("refused") ? 422 : path.startsWith("gone") && !this.answers.containsKey(path) ? 404 : 200, answer.length);
        exchange.getResponseBody().write(answer);
        exchange.close();
    }

    @Test
    void aValueIsSent() throws Exception
    {
        var order = new LinkedHashMap<String, Object>();
        order.put("id", "a/1");
        order.put("text", "Large order: 1 800 € & more");
        order.put("note", null);
        var key = Optional.of(List.of(new Header("Idempotency-Key", "order-{id}")));

        this.send("orders", Method.POST, Optional.empty(), Optional.empty(), key, order);
        this.send("orders/{id}", Method.PUT, Optional.of(Body.FORM), Optional.empty(), Optional.empty(), order);
        this.send("orders/{id}", Method.DELETE, Optional.empty(), Optional.empty(), Optional.empty(), order);
        this.send("notes", Method.PATCH, Optional.empty(), Optional.of("text/csv"), Optional.empty(), "a;b");

        assertEquals(List.of(
            "POST orders application/json order-a/1 2 {\"id\":\"a/1\",\"text\":\"Large order: 1 800 € & more\",\"note\":null}",
            "PUT orders/a%2F1 application/x-www-form-urlencoded null 2 id=a%2F1&text=Large%20order%3A%201%20800%20%E2%82%AC%20%26%20more",
            "DELETE orders/a%2F1 null null 2",
            "PATCH notes text/csv null 2 a;b"
        ), this.asked);
    }

    @Test
    void whatCantBeSentIsRefused()
    {
        var failed = assertThrows(HttpStatusException.class, () -> this.send("refused", Method.POST, Optional.empty(), Optional.empty(), Optional.empty(), "x"));
        assertEquals(422, failed.status());
        assertTrue(failed.getMessage().startsWith("POST "), failed.getMessage());
        assertThrows(IOException.class, () -> this.send("../admin", Method.POST, Optional.empty(), Optional.empty(), Optional.empty(), "x"));
        assertThrows(IllegalArgumentException.class, () -> this.send("orders", Method.POST, Optional.empty(), Optional.empty(), Optional.empty(), new ByteArrayInputStream(new byte[1])));
        /* A value can't add a header of its own */
        assertThrows(IllegalArgumentException.class, () -> this.send("orders", Method.POST, Optional.empty(), Optional.empty(), Optional.of(List.of(new Header("X-Name", "{}"))), "a\r\nX-Admin: yes"));
        assertEquals(1, this.asked.size());
    }

    /* As with a webhook: whoever reads the error of a run must not learn where to post */
    @Test
    void anAddressCanBeSecret() throws Exception
    {
        var address = "http://localhost:" + this.server.getAddress().getPort() + "/v1/refused";
        for (var known : List.of(address, address.replace("refused", "hooks/T0/s3cret")))
        {
            var webhook = new HttpApi(Optional.empty(), Optional.of(new Secret("WEBHOOK")), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), "shop", Duration.ofSeconds(20), Duration.ofSeconds(20));
            try (var session = webhook.open(_ -> Optional.of(known + "\n"))) {
                var send = new HttpSend<>(session, Optional.empty(), Method.POST, Optional.empty(), Optional.empty(), Optional.empty());
                if (known.endsWith("s3cret"))
                    send.transform("{}").close();
                else
                    assertTrue(assertThrows(HttpStatusException.class, () -> send.transform("{}")).getMessage().matches("POST http://localhost:\\d+/ returned 422: \\{}"));
                for (var next : List.of(known + "/../../x", known + "/not one"))
                    assertFalse(assertThrows(IOException.class, () -> session.open(next)).getMessage().contains("v1"));
            }
            assertFalse(assertThrows(IllegalArgumentException.class, () -> webhook.open(_ -> Optional.of("not one: s3cret"))).getMessage().contains("s3cret"));
        }
        assertEquals("POST hooks/T0/s3cret application/json null null {}", this.asked.getLast());
    }

    /* From Java 26 on, the time limit of a request is for its whole answer */
    @Test @EnabledForJreRange(minVersion = 26)
    void anAnswerThatNeverEndsCanEndWithItsTimeLimit() throws Exception
    {
        this.server.createContext("/v1/live", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("""
                {"at": "2026-12-30T15:58:00Z"}
                {"at": "2026-12-30T16:10:00Z"}
                {"at": "2026-12-30T16:33:00Z"}
                """.getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
        });
        try (var brief = new HttpSession(HttpClient.newHttpClient(), this.api.base(), Map.of(), Duration.ofSeconds(1))) {
            var hours = Collections.synchronizedList(new ArrayList<String>());
            Flow.createPipeline(hours(new HttpGet(brief, "live", OnTimeout.END), hours)).run();
            assertEquals(List.of("2026-12-30T15:00:00Z: 1", "2026-12-30T16:00:00Z: 2"), hours);

            hours.clear();
            assertThrows(RunException.class, () -> Flow.createPipeline(hours(new HttpGet(brief, "live"), hours)).run());
            assertEquals(List.of("2026-12-30T15:00:00Z: 1"), hours);
        }
    }

    private static Sink<String> hours(HttpGet live, List<String> hours)
    {
        return Flow.open(live)
            .stream(new CommonsJsonValues())
            .timed(order -> Instant.parse(order.get("at").asString()), Watermarks.bounded(Duration.ofSeconds(1)))
            .accumulate(Window.tumbling(Duration.ofHours(1)), (hour, orders) -> hour + ": " + orders.size())
            .sink(hours::add)
        ;
    }

    @Test
    void onlyATimeLimitEndsAnAnswer() throws Exception
    {
        /* As the JDK's client does */
        var timeout = new IOException("closed", new HttpTimeoutException("request timed out"));
        try (var whole = new EndAtTimeout(cut("1\n2\n", timeout)); var half = new EndAtTimeout(cut("{\"id\": 1}\n{\"id\": ", timeout)); var reset = new EndAtTimeout(cut("1\n", new IOException("Connection reset")))) {
            assertEquals("1\n2\n", new String(whole.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(-1, whole.read());
            assertThrows(IOException.class, reset::readAllBytes);
            assertThrows(IOException.class, reset::read);

            /* A value that is cut isn't taken for a whole one */
            var values = new CommonsJsonValues().transform(half);
            assertEquals(1, ((Next.Item<JsonNode>) values.next()).value().get("id").asInt());
            assertThrows(JacksonException.class, values::next);
        }
    }

    private static InputStream cut(String start, IOException why)
    {
        return new SequenceInputStream(new ByteArrayInputStream(start.getBytes(StandardCharsets.UTF_8)), new InputStream()
        {
            @Override
            public int read() throws IOException
            {
                throw why;
            }
        });
    }

    /* Whoever calls a flow that is an API gives its inputs */
    @Test
    void anInputStaysOnePartOfAPath() throws Exception
    {
        new HttpGet(this.api, "orders?note=${note}&n=${n}&id=${ids}", Map.of("note", "a b&n=3", "n", new BigDecimal("1.0"), "ids", List.of("x", "y,z"))).extract().close();
        new HttpGet(this.api, "orders/${id}/x", Map.of("id", "a/../b?c")).extract().close();
        new HttpGet(this.api, "${path}", Map.of("path", "orders?n=1")).extract().close();
        new HttpGetEach<>(this.api, "${day}/{id}", Map.of("day", "{id}")).transform(Map.of("id", 12)).close();
        for (var path : List.of("${path}", "orders/${path}"))
            assertThrows(IOException.class, () -> new HttpGet(this.api, path, Map.of("path", "../../admin")).extract(), path);

        assertEquals(List.of("orders?note=a%20b%26n%3D3&n=1&id=x,y%2Cz", "orders/a%2F..%2Fb%3Fc/x", "orders?n=1", "%7Bid%7D/12"), this.paths());
    }

    /* customers/../orders would be the orders of everybody, and orders/ all of them */
    @Test
    void aValueCantLeadToAnotherAddress() throws Exception
    {
        for (var id : List.of("", ".", ".."))
        {
            assertThrows(IllegalArgumentException.class, () -> new HttpGet(this.api, "customers/${id}/orders", Map.of("id", id)), id);
            assertThrows(IllegalArgumentException.class, () -> new HttpGetEach<>(this.api, "customers/{}/orders").transform(id), id);
            assertThrows(IllegalArgumentException.class, () -> this.send("orders/{id}", Method.DELETE, Optional.empty(), Optional.empty(), Optional.empty(), Map.of("id", id)), id);
        }
        assertThrows(IllegalArgumentException.class, () -> new HttpGet(this.api, "orders/${ids}", Map.of("ids", List.of())));
        assertEquals(List.of(), this.asked);

        /* In a query, they are values as any other */
        for (var text : List.of("", ".."))
            new HttpGetEach<>(this.api, "orders?note=${note}&q={}", Map.of("note", text)).transform(text).close();
        assertEquals(List.of("orders?note=&q=", "orders?note=..&q=.."), this.paths());
    }

    @Test
    void pagesAreFollowedHoweverTheyTellTheNextOne() throws Exception
    {
        this.answers.putAll(Map.of(
            "path", "{\"orders\":[1,2],\"next\":\"path?page=2\"}", "path?page=2", "{\"orders\":[3],\"next\":null}",
            "cursor?size=2", "{\"data\":{\"orders\":[1,2]},\"paging\":{\"next\":\"a=/\"}}", "cursor?size=2&after=a%3D%2F", "{\"data\":{\"orders\":[3]},\"paging\":{\"next\":false}}",
            "linked", "[1,2]", "linked?page=2", "[3]"
        ));
        assertEquals("[[1, 2], [3]]", this.pages(new HttpFollowPages(this.api, "path", Optional.of("orders"), Optional.of("next"), Optional.empty())));
        assertEquals("[[1, 2], [3]]", this.pages(new HttpFollowPages(this.api, "cursor?size=${size}", Optional.of("data.orders"), Optional.of("paging.next"), Optional.of("cursor?size=${size}&after={}"), Map.of("size", 2))));
        assertEquals("[[1, 2], [3]]", this.pages(new HttpFollowPages(this.api, "linked", Optional.empty(), Optional.empty(), Optional.empty())));
        assertThrows(IllegalArgumentException.class, () -> new HttpFollowPages(this.api, "x", Optional.empty(), Optional.empty(), Optional.of("x?after={}")));

        /* Some name one that was read, which would never end */
        this.answers.putAll(Map.of("round", "{\"orders\":[1],\"next\":\"round?page=2\"}", "round?page=2", "{\"orders\":[2],\"next\":\"round\"}"));
        assertThrows(Exception.class, () -> this.pages(new HttpFollowPages(this.api, "round", Optional.of("orders"), Optional.of("next"), Optional.empty())));
        assertEquals(List.of("round", "round?page=2"), this.paths().subList(6, 8));
    }

    @Test
    void pagesAreCountedUntilOneIsEmpty() throws Exception
    {
        this.answers.putAll(Map.of("orders?page=1", "[1,2]", "orders?page=2", "[3]", "orders?page=3", "[]", "all?from=0", "{\"all\":[1,2]}", "all?from=2", "{\"all\":[3]}", "same?page=1", "[1]", "same?page=2", "[1]"));
        assertEquals("[[1, 2], [3]]", this.pages(new HttpCountPages(this.api, "orders?page={}", Optional.empty(), 1, 1)));
        assertEquals("[[1, 2], [3]]", this.pages(new HttpCountPages(this.api, "all?from={}", Optional.of("all"), 0, 2)));
        /* An API that ignores the number has no last page */
        assertThrows(Exception.class, () -> this.pages(new HttpCountPages(this.api, "same?page={}", Optional.empty(), 1, 1)));
        assertEquals(List.of("orders?page=1", "orders?page=2", "orders?page=3", "all?from=0", "all?from=2", "all?from=3", "same?page=1", "same?page=2"), this.paths());
        assertThrows(IllegalArgumentException.class, () -> new HttpCountPages(this.api, "orders", Optional.empty(), 1, 1));
    }

    @Test
    void noItemIsLeftOutWhenPagesAreShort() throws Exception
    {
        /* Asked for 100 of them, some servers give 2 at most */
        this.answers.putAll(Map.of("few?from=0", "[1,2]", "few?from=2", "[3,4]", "few?from=4", "[5]", "few?from=5", "[]"));
        assertEquals("[[1, 2], [3, 4], [5]]", this.pages(new HttpCountPages(this.api, "few?from={}", Optional.empty(), 0, 100)));
    }

    @Test
    void aPageThatIsntThereIsAfterTheLastOne() throws Exception
    {
        this.answers.putAll(Map.of("gone?page=1", "[1,2]", "gone?page=2", "[3]"));
        assertEquals("[[1, 2], [3]]", this.pages(new HttpCountPages(this.api, "gone?page={}", Optional.empty(), 1, 1)));
        /* The first one is a wrong path */
        assertThrows(Exception.class, () -> this.pages(new HttpCountPages(this.api, "gone/x?page={}", Optional.empty(), 1, 1)));
    }

    private void send(String path, Method method, Optional<Body> body, Optional<String> type, Optional<List<Header>> headers, Object value) throws Exception
    {
        try (InputStream answer = new HttpSend<>(this.api, Optional.of(path), method, body, type, headers).transform(value)) {
            answer.readAllBytes();
        }
    }

    private String pages(Slice<Void, FlowOut<List<JsonNode>>> pages) throws Exception
    {
        var all = pages.apply(null).accumulate().collect();
        return Flow.createPipeline(all).run().get(all).toString();
    }

    private List<String> paths()
    {
        return this.asked.stream().map(line -> line.split(" ")[1]).toList();
    }
}
