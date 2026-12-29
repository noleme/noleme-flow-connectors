package com.noleme.flow.playground.engine.chat.assistant;

import com.noleme.flow.connect.agent.provider.Anthropic;
import com.noleme.flow.connect.agent.provider.Compatible;
import com.noleme.flow.connect.agent.provider.Provider;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.settings.Secret;
import com.noleme.flow.playground.TestProperties;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.chat.ChatProperties;
import com.noleme.flow.playground.engine.chat.Chats;
import com.noleme.flow.playground.engine.chat.Said;
import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tools are the real ones. The APIs are made up. */
@QuarkusTest
class ModelAssistantTest
{
    @TestHTTPResource("/mcp") URI tools;

    @Inject Chats chats;

    private HttpServer api;
    private final List<JsonNode> asked = new ArrayList<>();
    private final Queue<String> answers = new ConcurrentLinkedQueue<>();

    @BeforeEach
    void start() throws IOException
    {
        this.api = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.api.createContext("/v1/", exchange -> {
            this.asked.add(Formats.JSON.readTree(exchange.getRequestBody()));
            var answer = this.answers.poll();
            exchange.getResponseHeaders().add("Content-Type", answer == null ? "application/json" : "text/event-stream");
            var bytes = (answer == null ? "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}" : answer).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(answer == null ? 401 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        this.api.start();
    }

    @AfterEach
    void stop()
    {
        this.api.stop(0);
    }

    @Test
    void callsTheToolsUntilItCanAnswer() throws Exception
    {
        this.answers.add(message("tool_use", call("t-1", "playground_workspaces", "{}"), call("t-2", "playground_stop", "{\\\"id\\\":\\\"nope\\\"}")));
        this.answers.add(message("end_turn", text("There is "), text("one")));
        this.answers.add(message("end_turn", text("As I said")));
        var assistant = this.assistant().begin("a chat");

        var said = said(assistant, "Which ones?");
        assertEquals(List.of(
            new Said.Call("t-1", "workspaces", Formats.JSON.createObjectNode()),
            new Said.Call("t-2", "stop", Formats.JSON.readTree("{\"id\":\"nope\"}")),
            new Said.Called("t-1", false),
            /* Nobody has this chat open, to agree */
            new Said.Called("t-2", true),
            new Said.Text("There is "),
            new Said.Text("one")
        ), said);
        var first = this.asked.getFirst();
        assertEquals("claude-opus-5-6", first.path("model").asString());
        assertTrue(first.path("tools").valueStream().map(tool -> tool.path("name").asString()).toList().containsAll(List.of("playground_look", "playground_run", "web_search", "web_fetch")));
        assertTrue(this.asked.get(1).at("/messages/2/content/0/content").toString().contains("default"), this.asked.get(1).path("messages").toString());

        assertEquals(List.of(new Said.Text("As I said")), said(assistant, "And?"));
        assertEquals(List.of("user", "assistant", "user", "assistant", "user"), this.asked.get(2).path("messages").valueStream().map(message -> message.path("role").asString()).toList());
    }

    @Test
    void tellsWhyItCannotAnswer() throws Exception
    {
        this.answers.add(message("refusal"));
        assertEquals("The model declined to answer", assertThrows(IOException.class, () -> said(this.assistant().begin("a chat"), "Hello")).getMessage());
        assertTrue(assertThrows(Exception.class, () -> said(this.assistant().begin("a chat"), "Hello")).getMessage().contains("invalid x-api-key"));

        /* The chat opens without a key: only its answer needs one */
        var keyless = new ModelAssistant(() -> this.anthropic().open(_ -> Optional.empty()), TestProperties.of(ChatProperties.class), "Be brief", () -> this.tools).begin("a chat");
        assertTrue(assertThrows(Exception.class, () -> said(keyless, "Hello")).getMessage().contains("KEY"));
    }

    @Test
    void answersWithAnotherProvider() throws Exception
    {
        this.answers.add(part("{\"tool_calls\":[{\"index\":0,\"id\":\"t-1\",\"type\":\"function\",\"function\":{\"name\":\"playground_workspaces\",\"arguments\":\"{}\"}}]}", "tool_calls"));
        this.answers.add(part("{\"content\":\"There is one\"}", "stop"));
        var ollama = new Compatible("a-model", URI.create("http://127.0.0.1:" + this.api.getAddress().getPort() + "/v1"), Optional.empty(), Duration.ofSeconds(10), 1);

        assertEquals(List.of(
            new Said.Call("t-1", "workspaces", Formats.JSON.createObjectNode()),
            new Said.Called("t-1", false),
            new Said.Text("There is one")
        ), said(this.assistant(ollama).begin("a chat"), "Which ones?"));
        var last = this.asked.getLast().path("messages");
        assertEquals("Be brief", last.at("/0/content").asString());
        assertTrue(last.at("/3/content").asString().contains("default"), last.toString());
    }

    /* A call that is refused lets the model go on: not once it's stopped */
    @Test
    void stopsWhileACallWaits() throws Exception
    {
        this.answers.add(message("tool_use", call("t-1", "playground_stop", "{\\\"id\\\":\\\"nope\\\"}")));
        this.answers.add(message("end_turn", text("Nobody reads this")));
        QuarkusMock.installMockForType(this.assistant(), Assistant.class);
        var chat = this.chats.open(Person.ANYONE);
        var isAsked = new CountDownLatch(1);
        var isOver = new CountDownLatch(1);
        this.chats.say(Person.ANYONE, chat, "a page", "Stop it").orElseThrow().onTermination().invoke(isOver::countDown).subscribe().with(said -> {
            if (said instanceof Said.Ask)
                isAsked.countDown();
        });
        assertTrue(isAsked.await(5, TimeUnit.SECONDS));
        this.chats.stop(Person.ANYONE, chat);
        assertTrue(isOver.await(5, TimeUnit.SECONDS));
        Thread.sleep(200);
        assertEquals(1, this.asked.size());
    }

    private Assistant assistant()
    {
        return this.assistant(this.anthropic());
    }

    private Assistant assistant(Provider provider)
    {
        return new ModelAssistant(() -> provider.open(_ -> Optional.of("a key")), TestProperties.of(ChatProperties.class), "Be brief", () -> this.tools);
    }

    private Provider anthropic()
    {
        return new Anthropic("claude-opus-5-6", new Secret("KEY"), true, Optional.empty(), Optional.of(URI.create("http://127.0.0.1:" + this.api.getAddress().getPort())), Duration.ofSeconds(10), 1);
    }

    private static List<Said> said(Conversation conversation, String text) throws Exception
    {
        var said = new ArrayList<Said>();
        conversation.answer(text, said::add);
        return said;
    }

    private static String text(String text)
    {
        return "{\"type\":\"text\",\"text\":\"\"}|{\"type\":\"text_delta\",\"text\":\"" + text + "\"}";
    }

    private static String call(String id, String tool, String input)
    {
        return "{\"type\":\"tool_use\",\"id\":\"" + id + "\",\"name\":\"" + tool + "\",\"input\":{}}|{\"type\":\"input_json_delta\",\"partial_json\":\"" + input + "\"}";
    }

    /** The events of an answer, from the start and the only change of each of its parts. */
    private static String message(String reason, String... parts)
    {
        var events = new StringBuilder(event("message_start", "\"message\":{\"id\":\"m\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-opus-5-6\",\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":1,\"output_tokens\":1}}"));
        for (int i = 0; i < parts.length; i++)
        {
            var part = parts[i].split("\\|");
            events.append(event("content_block_start", "\"index\":" + i + ",\"content_block\":" + part[0]));
            events.append(event("content_block_delta", "\"index\":" + i + ",\"delta\":" + part[1]));
            events.append(event("content_block_stop", "\"index\":" + i));
        }
        return events + event("message_delta", "\"delta\":{\"stop_reason\":\"" + reason + "\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":2}") + event("message_stop", null);
    }

    /** An answer in the format of OpenAI, in a single part. */
    private static String part(String delta, String reason)
    {
        return "data: {\"choices\":[{\"index\":0,\"delta\":" + delta + ",\"finish_reason\":\"" + reason + "\"}]}\n\ndata: [DONE]\n\n";
    }

    private static String event(String type, String more)
    {
        return "event: " + type + "\ndata: {\"type\":\"" + type + "\"" + (more == null ? "" : "," + more) + "}\n\n";
    }
}
