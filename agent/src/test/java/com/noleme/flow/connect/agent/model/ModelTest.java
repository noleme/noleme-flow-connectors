package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.AgentField;
import com.noleme.flow.connect.agent.AgentField.Type;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentProperties.Effort;
import com.noleme.flow.connect.agent.tool.AgentTool;
import com.noleme.flow.connect.support.FakeWeb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each provider has to do. The API is made up: nothing is sent to a real one. */
abstract class ModelTest
{
    protected static final JsonMapper JSON = new JsonMapper();

    protected FakeWeb web;
    protected AgentModel model;
    /* What the API answers, one after the other, then that the key is wrong */
    protected final Queue<String> answers = new ConcurrentLinkedQueue<>();

    protected abstract String path();
    protected abstract AgentModel open(Duration timeout);
    protected abstract String says(String text);
    protected abstract String calls(String tool, String input);
    protected abstract String stopsAt(Stop stop);
    /** What the model was told by the tool that it called. */
    protected abstract String toldByTool(JsonNode request);

    protected enum Stop { REFUSAL, LENGTH }

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
        this.web.put(this.path(), exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            var answer = this.answers.poll();
            FakeWeb.page(answer == null ? 401 : 200, answer == null ? "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"wrong key\"}}" : answer).handle(exchange);
        });
        this.model = this.open(Duration.ofSeconds(10));
    }

    @AfterEach
    void stop()
    {
        this.model.close();
        this.web.close();
    }

    @Test
    void callsItsTools() throws Exception
    {
        var left = AgentTool.of("stock", "How many are left", List.of(AgentField.of("product", Type.TEXT, "Its name")), asked -> asked.get("product") + ": 12");
        this.answers.add(this.calls("stock", "{\"product\":\"mug\"}"));
        this.answers.add(this.says("12 are left"));
        assertEquals("12 are left", this.model.answer(asking(AgentProperties.DEFAULT, left)));
        assertEquals("mug: 12", this.toldByTool(this.asked(1)));
        assertTrue(this.asked(0).path("tools").toString().contains("\"required\":[\"product\"]"));

        /* The model can do something else */
        var broken = new AgentTool("stock", "Broken", Map.of("type", "object"), _ -> { throw new IOException("no such shop"); });
        this.answers.add(this.calls("stock", "{}"));
        this.answers.add(this.says("I can't tell"));
        assertEquals("I can't tell", this.model.answer(asking(AgentProperties.DEFAULT, broken)));
        assertEquals("This failed: no such shop", this.toldByTool(this.asked(3)));
    }

    @Test
    void tellsWhyThereIsNoAnswer()
    {
        this.answers.add(this.stopsAt(Stop.REFUSAL));
        assertEquals("The model declined to answer: not this", this.failure(AgentProperties.DEFAULT));
        this.answers.add(this.stopsAt(Stop.LENGTH));
        assertEquals("The answer has more than 100 tokens. Raise longest_answer, or ask for less", this.failure(new AgentProperties(Optional.empty(), 100, 1)));

        var runs = new AtomicInteger();
        var tool = new AgentTool("again", "Goes on", Map.of("type", "object"), _ -> "" + runs.incrementAndGet());
        this.answers.addAll(List.of(this.calls("again", "{}"), this.calls("again", "{}"), this.says("Done")));
        var error = assertThrows(IOException.class, () -> this.model.answer(asking(new AgentProperties(Optional.empty(), 100, 2), tool)));
        assertEquals("The agent still has no answer after 2 turns. Raise turns, or ask for less", error.getMessage());
        assertEquals(5 - 1, this.web.requests().size());
        assertTrue(runs.get() <= 2);

        this.answers.clear();
        assertTrue(this.failure(AgentProperties.DEFAULT).contains("wrong key"));
    }

    @Test
    void takesLongAnswers() throws Exception
    {
        this.answers.add(this.says("Done"));
        assertEquals("Done", this.model.answer(asking(new AgentProperties(Optional.of(Effort.MAX), 128_000, 1))));
    }

    @Test
    void stopsAnAnswerThatNeverEnds() throws Exception
    {
        this.web.put(this.path(), exchange -> {
            exchange.sendResponseHeaders(200, 0);
            for (int i = 0; i < 200; i++)
            {
                exchange.getResponseBody().write(' ');
                exchange.getResponseBody().flush();
                sleep(Duration.ofMillis(50));
            }
        });
        try (var hurried = this.open(Duration.ofMillis(300))) {
            var error = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertThrows(IOException.class, () -> hurried.answer(asking(AgentProperties.DEFAULT))));
            assertTrue(error.getMessage().contains("takes too long") || error.getMessage().contains("takes more than 0.3 s"), error.getMessage());
        }
        /* As when the run is stopped */
        var isOver = new CountDownLatch(1);
        var waiting = Thread.ofVirtual().start(() -> {
            assertThrows(Exception.class, () -> this.model.answer(asking(AgentProperties.DEFAULT)));
            isOver.countDown();
        });
        sleep(Duration.ofMillis(300));
        waiting.interrupt();
        assertTrue(isOver.await(3, TimeUnit.SECONDS));
    }

    @Test
    void stopsWhileAToolRuns() throws Exception
    {
        var isRunning = new CountDownLatch(1);
        var isOver = new CountDownLatch(1);
        var slow = new AgentTool("slow", "Takes long", Map.of("type", "object"), _ -> {
            isRunning.countDown();
            Thread.sleep(Duration.ofMinutes(1));
            return "";
        });
        this.answers.addAll(List.of(this.calls("slow", "{}"), this.says("Done")));
        var asking = Thread.ofVirtual().start(() -> {
            assertThrows(Exception.class, () -> this.model.answer(asking(AgentProperties.DEFAULT, slow)));
            isOver.countDown();
        });
        assertTrue(isRunning.await(5, TimeUnit.SECONDS));
        asking.interrupt();
        assertTrue(isOver.await(3, TimeUnit.SECONDS));
    }

    protected String failure(AgentProperties properties)
    {
        return assertThrows(Exception.class, () -> this.model.answer(asking(properties))).getMessage();
    }

    protected JsonNode asked(int at)
    {
        return JSON.readTree(this.web.requests().get(at).body());
    }

    protected static AgentQuestion asking(AgentProperties properties, AgentTool... tools)
    {
        return new AgentQuestion(Optional.of("Be brief"), "Sum it up", List.of(tools), List.of(), Optional.empty(), properties);
    }

    protected static AgentQuestion askingFor(AgentField... fields)
    {
        return new AgentQuestion(Optional.empty(), "Read it", List.of(), List.of(), Optional.of(AgentField.schemaOf(List.of(fields))), AgentProperties.DEFAULT);
    }

    protected static void sleep(Duration time)
    {
        try {
            Thread.sleep(time);
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }
}
