package com.noleme.flow.connect.agent.model;

import com.noleme.flow.connect.agent.AgentField;
import com.noleme.flow.connect.agent.AgentField.Type;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentProperties.Effort;
import com.noleme.flow.connect.support.FakeWeb;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
