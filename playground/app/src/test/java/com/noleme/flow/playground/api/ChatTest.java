package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.chat.Said;
import com.noleme.flow.playground.engine.chat.assistant.Assistant;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.MultiMap;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class ChatTest
{
    @TestHTTPResource URI address;

    private static final Map<String, Object> FLOW = Map.of("name", "from a chat", "yaml", "steps: {}");

    @Test
    void asksBeforeItChangesSomething() throws Exception
    {
        /* Reads, then makes a flow, then stops one that isn't there */
        answers((question, page) -> {
            page.accept(new Said.Text(question.text()));
            for (var call : List.of(Map.entry("workspaces", Map.<String, Object>of()), Map.entry("createFlow", FLOW), Map.entry("stop", Map.<String, Object>of("id", "nope"))))
                page.accept(new Said.Text(call(question, call.getKey(), call.getValue())));
        });
        try (var no = this.say(this.open(), "Do it")) {
            var read = no.text();
            assertTrue(read.startsWith("<page>the flow f, in the workspace default</page>\nDo it"), read);
            assertTrue(read.contains("\"id\":\"default\""), "nobody is asked for what only reads");
            var ask = no.next();
            assertEquals("ask createFlow steps: {}", ask.path("kind").asString() + " " + ask.path("tool").asString() + " " + ask.at("/arguments/yaml").asString());
            assertEquals(200, no.reply(ask, "NO"));
            assertTrue(no.text().contains("The person said no to this call"));
            assertEquals(409, no.reply(ask, "YES"), "it was refused");
            assertEquals(200, no.reply(no.next(), "NO"));
            no.next();
            assertNull(no.next());
        }
        assertTrue(call(null, "flows", Map.of("size", 100)).lines().noneMatch(line -> line.contains("from a chat")));

        var chat = this.open();
        try (var always = this.say(chat, "Do it")) {
            always.text();
            assertEquals(200, always.reply(always.next(), "ALWAYS"));
            var made = Formats.JSON.readTree(always.next().path("text").asString());
            try {
                assertEquals("from a chat", made.path("name").asString());
                assertTrue(always.next().path("text").asString().contains("It doesn't exist"), "it isn't asked again");
                assertNull(always.next());
            }
            finally {
                this.send("DELETE", "/api/flows/" + made.path("id").asString(), null);
            }
        }
    }

    /* Someone who leaves the page by mistake finds the chat again, with what was said meanwhile */
    @Test
    void goesOnWithoutThePage() throws Exception
    {
        answers((question, page) -> {
            page.accept(new Said.Text("I "));
            page.accept(new Said.Text("make it"));
            page.accept(new Said.Text(": " + call(question, "createFlow", FLOW).lines().findFirst().orElseThrow()));
        });
        var chat = this.open();
        try (var left = this.say(chat, "Do it")) {
            assertTrue(left.next().path("text").asString().startsWith("I "));
        }

        var ask = this.comesBack(chat);
        try (var again = this.follow(chat); var other = this.follow(chat)) {
            again.next();
            again.text();
            assertEquals(ask, again.next(), "it still waits");
            assertEquals(200, again.reply(ask, "NO"));
            assertTrue(again.next().path("text").asString().startsWith(": The person said no"));
            assertNull(again.next());
            assertEquals(List.of("mine", "text", "ask", "text"), other.kinds(), "each page has all of it");
        }
        try (var over = this.follow(chat)) {
            assertEquals(List.of("mine", "text"), over.kinds(), "nothing waits any more");
        }
        assertEquals(404, this.send("GET", "/api/chats/nope/messages", null));
    }

    @Test
    void stopsWhenItsTold() throws Exception
    {
        var isStopped = new CountDownLatch(1);
        var refused = new AtomicReference<String>();
        answers((question, page) -> {
            if (question.text().endsWith("And that"))
            {
                page.accept(new Said.Text("Hello"));
                return;
            }
            page.accept(new Said.Text("I make it"));
            var asking = Thread.startVirtualThread(() -> refused.set(call(question, "createFlow", FLOW)));
            try {
                Thread.sleep(60_000);
            }
            finally {
                isStopped.countDown();
                Thread.interrupted();
                asking.join();
                page.accept(new Said.Text("too late"));
            }
        });
        var chat = this.open();
        try (var answer = this.say(chat, "Do it")) {
            answer.next();
            assertEquals("ask", answer.next().path("kind").asString());
            assertEquals(409, this.send("POST", "/api/chats/" + chat + "/messages", "{\"text\":\"And that\",\"workspace\":\"default\"}"), "one at a time");
            assertEquals(204, this.send("DELETE", "/api/chats/" + chat + "/answer", null));
            assertTrue(isStopped.await(0, TimeUnit.SECONDS));
            assertTrue(refused.get().contains("The person said no"), refused.get());
            assertNull(answer.next());
        }
        try (var next = this.say(chat, "And that")) {
            assertEquals("Hello", next.next().path("text").asString());
        }
        assertEquals(204, this.send("DELETE", "/api/chats/" + chat + "/answer", null), "there is nothing to stop");
    }

    @Test
    void tellsWhatGoesWrong() throws Exception
    {
        answers((_, _) -> {
            throw new IOException("no such command");
        });
        var chat = this.open();
        for (int i = 0; i < 2; i++)
            try (var answer = this.say(chat, "Hello")) {
                assertEquals("{\"kind\":\"failed\",\"message\":\"The assistant can't answer: no such command\"}", answer.next().toString());
                assertNull(answer.next());
            }
        assertEquals(404, this.send("POST", "/api/chats/nope/messages", "{\"text\":\"Hello\",\"workspace\":\"default\"}"));
        assertEquals(409, this.send("PUT", "/api/chats/" + chat + "/asks/nope", "{\"reply\":\"YES\"}"));
    }

    /* The header alone opens nothing */
    @Test
    void aCallFromNoChatIsRefused()
    {
        assertTrue(call(new Question("nope", ""), "createFlow", FLOW).contains("The person said no"));
    }

    private static void answers(Answering answering)
    {
        QuarkusMock.installMockForType(chat -> (text, page) -> answering.answer(new Question(chat, text), page), Assistant.class);
    }

    /** As the assistants do, unless there is no question: any other agent. */
    private static String call(Question question, String tool, Map<String, Object> given)
    {
        var client = McpAssured.newStreamableClient()
            .setAdditionalHeaders(_ -> question == null ? MultiMap.caseInsensitiveMultiMap() : MultiMap.caseInsensitiveMultiMap().add(Assistant.PASS, question.chat()))
            .build()
            .connect();
        try {
            var texts = new ArrayList<String>();
            client.when().toolsCall(tool, given, answer -> answer.content().forEach(content -> texts.add(content.asText().text()))).thenAssertResults();
            return String.join("\n", texts);
        }
        finally {
            client.disconnect();
        }
    }

    private String open() throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            return Formats.JSON.readTree(client.send(this.request("POST", "/api/chats", ""), BodyHandlers.ofString()).body()).at("/payload/id").asString();
        }
    }

    private int send(String method, String path, String body) throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(this.request(method, path, body == null ? "" : body), BodyHandlers.ofString()).statusCode();
        }
    }

    /** With the headers of the page. */
    private HttpRequest request(String method, String path, String body)
    {
        return HttpRequest.newBuilder(this.address.resolve(path)).header("X-Requested-With", "JavaScript").header("Accept", "application/json, application/x-ndjson").header("Content-Type", "application/json").method(method, BodyPublishers.ofString(body)).build();
    }

    private Listening say(String chat, String text) throws Exception
    {
        var client = HttpClient.newHttpClient();
        var body = "{\"text\":\"" + text + "\",\"workspace\":\"default\",\"flow\":\"f\"}";
        return new Listening(chat, client, new BufferedReader(new InputStreamReader(client.send(this.request("POST", "/api/chats/" + chat + "/messages", body), BodyHandlers.ofInputStream()).body())));
    }

    /** To a chat that waits for a reply. */
    private JsonNode comesBack(String chat) throws Exception
    {
        try (var back = this.follow(chat)) {
            assertEquals("{\"kind\":\"mine\",\"text\":\"Do it\"}", back.next().toString());
            assertEquals("I make it", back.text());
            var ask = back.next();
            assertEquals("createFlow", ask.path("tool").asString());
            return ask;
        }
    }

    private Listening follow(String chat) throws Exception
    {
        var client = HttpClient.newHttpClient();
        return new Listening(chat, client, new BufferedReader(new InputStreamReader(client.send(this.request("GET", "/api/chats/" + chat + "/messages", ""), BodyHandlers.ofInputStream()).body())));
    }

    /** The page, while it reads an answer. */
    private record Question(String chat, String text) {}

    private interface Answering
    {
        void answer(Question question, Consumer<Said> page) throws IOException, InterruptedException;
    }

    private final class Listening implements AutoCloseable
    {
        private final String chat;
        private final HttpClient client;
        private final BufferedReader lines;
        /* Read, but not given yet */
        private JsonNode ahead;

        Listening(String chat, HttpClient client, BufferedReader lines)
        {
            this.chat = chat;
            this.client = client;
            this.lines = lines;
        }

        /** Null at the end. */
        JsonNode next() throws IOException
        {
            var next = this.ahead;
            this.ahead = null;
            if (next != null)
                return next;
            var line = this.lines.readLine();
            return line == null ? null : Formats.JSON.readTree(line);
        }

        /** The texts up to something else, together: where they are cut depends on when the page began to read. */
        String text() throws IOException
        {
            var text = new StringBuilder();
            var next = this.next();
            for (; next != null && next.path("kind").asString().equals("text"); next = this.next())
                text.append(next.path("text").asString());
            this.ahead = next;
            return text.toString();
        }

        /** What is left, up to the end. */
        List<String> kinds() throws IOException
        {
            var kinds = new ArrayList<String>();
            for (var one = this.next(); one != null; one = this.next())
                kinds.add(one.path("kind").asString());
            return kinds;
        }

        int reply(JsonNode ask, String reply) throws Exception
        {
            return ChatTest.this.send("PUT", "/api/chats/" + this.chat + "/asks/" + ask.path("id").asString(), "{\"reply\":\"" + reply + "\"}");
        }

        @Override
        public void close() throws IOException
        {
            this.client.shutdownNow();
            this.lines.close();
        }
    }
}
