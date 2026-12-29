package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.AgentField;
import com.noleme.flow.connect.agent.AgentField.Type;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentProperties.Effort;
import com.noleme.flow.connect.agent.model.AgentEvent.Call;
import com.noleme.flow.connect.agent.model.AgentEvent.Called;
import com.noleme.flow.connect.agent.model.AgentEvent.Text;
import com.noleme.flow.connect.agent.tool.AgentTool;
import com.noleme.flow.connect.support.FakeWeb;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenAiModelTest extends ModelTest
{
    @Test
    void tellsTheModelWhatToDo() throws Exception
    {
        this.answers.addAll(List.of(this.says("It rains"), this.says("Fine")));
        assertEquals("It rains", this.model.answer(asking(AgentProperties.DEFAULT.withEffort(Effort.LOW))));
        assertEquals("{\"model\":\"a-model\",\"max_completion_tokens\":16000,\"reasoning_effort\":\"low\",\"messages\":[{\"role\":\"system\",\"content\":\"Be brief\"},{\"role\":\"user\",\"content\":\"Sum it up\"}]}", this.web.requests().getFirst().body());
        assertEquals("Bearer a key", this.web.requests().getFirst().headers().get("Authorization").getFirst());

        /* A server of one's own: no key, and the older name of the limit */
        try (var other = new OpenAiModel(OpenAiProperties.compatible(this.web.uri("/v1/")), Optional.empty(), "small")) {
            other.answer(asking(AgentProperties.DEFAULT));
        }
        assertEquals("{\"model\":\"small\",\"max_tokens\":16000,\"messages\":[{\"role\":\"system\",\"content\":\"Be brief\"},{\"role\":\"user\",\"content\":\"Sum it up\"}]}", this.web.requests().getLast().body());
        assertFalse(this.web.requests().getLast().headers().containsKey("Authorization"));
    }

    @Test
    void answersInJson() throws Exception
    {
        this.answers.add(this.says("{\"city\":\"Brest\"}"));
        assertEquals("{\"city\":\"Brest\"}", this.model.answer(askingFor(AgentField.of("city", Type.TEXT, "Where"))));
        var format = this.asked(0).path("response_format");
        assertEquals("json_schema", format.path("type").asString());
        assertTrue(format.at("/json_schema/strict").asBoolean());
        assertEquals("[\"city\"]", format.at("/json_schema/schema/required").toString());
    }

    /* Each server has its own way with the parts */
    @Test
    void followsOtherServers() throws Exception
    {
        var told = new ArrayList<AgentEvent>();
        var tool = new AgentTool("again", "Goes on", Map.of("type", "object"), input -> "" + input);
        var replies = new ArrayDeque<>(List.of(
            /* Whole calls, all of them numbered 0 */
            part(Map.of("tool_calls", List.of(Map.of("index", 0, "id", "t-1", "function", Map.of("name", "again", "arguments", "{\"n\":1}")))))
                + part(Map.of("tool_calls", List.of(Map.of("index", 0, "id", "t-2", "function", Map.of("name", "again", "arguments", "{\"n\":2}")))))
                + data(Map.of("choices", List.of(Map.of("index", 0, "delta", Map.of(), "finish_reason", "stop")))),
            part(Map.of("content", "It ")) + data(Map.of("error", Map.of("message", "out of memory")))
        ));
        this.web.put(this.path(), exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            FakeWeb.page(200, replies.remove()).handle(exchange);
        });
        var error = assertThrows(IOException.class, () -> this.model.begin().answer(asking(AgentProperties.DEFAULT, tool), told::add));
        assertEquals("The answer stopped before its end: out of memory", error.getMessage());
        assertEquals(List.of(new Call("t-1", "again", Map.of("n", 1)), new Called("t-1", false), new Call("t-2", "again", Map.of("n", 2)), new Called("t-2", false), new Text("It ")), told);

        /* One that only gives whole turns */
        told.clear();
        this.web.put(this.path(), this.says("Hello"));
        assertEquals("Hello", this.model.begin().answer(asking(AgentProperties.DEFAULT), told::add));
        assertEquals(List.of(new Text("Hello")), told);
    }

    @Test
    void asksAgainWhenItIsTooBusy() throws Exception
    {
        var statuses = new ArrayDeque<>(List.of(429, 503, 200, 500, 500, 500));
        this.web.put(this.path(), exchange -> FakeWeb.page(statuses.remove(), this.says("Done")).handle(exchange));
        assertEquals("Done", this.model.answer(asking(AgentProperties.DEFAULT)));
        assertTrue(this.failure(AgentProperties.DEFAULT).startsWith("127.0.0.1 refused the request (500): "));
        assertTrue(statuses.isEmpty());
    }

    @Test
    void tellsThatTheAddressIsWrong()
    {
        this.web.put(this.path(), "<html>Welcome</html>");
        assertTrue(this.failure(AgentProperties.DEFAULT).contains("doesn't answer in JSON. Check the address: <html>"));
        this.web.close();
        assertTrue(this.failure(AgentProperties.DEFAULT).startsWith("127.0.0.1 can't be reached"));
    }

    @Override
    protected String path()
    {
        return "/v1/chat/completions";
    }

    @Override
    protected AgentModel open(Duration timeout)
    {
        URI base = this.web.uri("/v1");
        return new OpenAiModel(new OpenAiProperties(base, OpenAiProperties.DEFAULT.limit(), timeout, 3, Duration.ofMillis(10), Duration.ofMillis(20), 100), Optional.of("a key"), "a-model");
    }

    @Override
    protected String says(String text)
    {
        return choice("stop", Map.of("role", "assistant", "content", text));
    }

    @Override
    protected String calls(String tool, String input)
    {
        return choice("tool_calls", Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "t-1", "type", "function", "function", Map.of("name", tool, "arguments", input)))));
    }

    @Override
    protected String stopsAt(Stop stop)
    {
        return switch (stop) {
            case LENGTH -> choice("length", Map.of("role", "assistant", "content", "It is"));
            case REFUSAL -> choice("stop", Map.of("role", "assistant", "refusal", "not this"));
        };
    }

    @Override
    protected String inParts(JsonNode answer)
    {
        var message = answer.at("/choices/0/message");
        var parts = new StringBuilder(part(Map.of("role", "assistant", "content", "")));
        for (var piece : pieces(message.path("content").asString("")))
            parts.append(part(Map.of("content", piece)));
        if (message.has("refusal"))
            parts.append(part(Map.of("refusal", message.path("refusal").asString())));
        for (var call : message.path("tool_calls"))
        {
            var input = call.at("/function/arguments").asString();
            parts.append(part(Map.of("tool_calls", List.of(Map.of("index", 0, "id", call.path("id").asString(), "type", "function", "function", Map.of("name", call.at("/function/name").asString(), "arguments", ""))))));
            for (var piece : pieces(input))
                parts.append(part(Map.of("tool_calls", List.of(Map.of("index", 0, "function", Map.of("arguments", piece))))));
        }
        return ": hello\n\n" + parts + data(Map.of("choices", List.of(Map.of("index", 0, "delta", Map.of(), "finish_reason", answer.at("/choices/0/finish_reason").asString())))) + data(Map.of("choices", List.of(), "usage", answer.path("usage"))) + "data: [DONE]\n\n";
    }

    private static String part(Map<String, Object> delta)
    {
        return data(Map.of("model", "a-model-2026", "choices", List.of(Map.of("index", 0, "delta", delta))));
    }

    private static String data(Map<String, Object> part)
    {
        return "data: " + JSON.writeValueAsString(part) + "\n\n";
    }

    @Override
    protected String toldByTool(JsonNode request)
    {
        assertEquals("t-1", request.at("/messages/3/tool_call_id").asString());
        return request.at("/messages/3/content").asString();
    }

    private static String choice(String reason, Map<String, Object> message)
    {
        return JSON.writeValueAsString(Map.of("model", "a-model-2026", "choices", List.of(Map.of("index", 0, "finish_reason", reason, "message", message)), "usage", Map.of("prompt_tokens", 1000, "completion_tokens", 20)));
    }
}
