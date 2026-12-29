package com.noleme.flow.connect.agent.model;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.noleme.flow.connect.agent.AgentField;
import com.noleme.flow.connect.agent.AgentField.Type;
import com.noleme.flow.connect.agent.AgentProperties;
import com.noleme.flow.connect.agent.AgentProperties.Effort;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnthropicModelTest extends ModelTest
{
    @Test
    void tellsTheModelWhatToDo() throws Exception
    {
        this.answers.add(message("end_turn", Map.of("type", "thinking", "thinking", "", "signature", "s"), text("It rains "), text("in Brest")));
        assertEquals("It rains in Brest", this.model.answer(asking(AgentProperties.DEFAULT.withEffort(Effort.LOW))));
        this.answers.add(this.says("Fine"));
        this.model.answer(asking(AgentProperties.DEFAULT));

        assertEquals("low", this.asked(0).at("/output_config/effort").asString());
        assertTrue(this.asked(1).at("/output_config/effort").isMissingNode());
        assertEquals("claude-opus-5-6", this.asked(0).path("model").asString());
        assertEquals("Be brief", this.asked(0).path("system").asString());
        assertEquals("Sum it up", this.asked(0).at("/messages/0/content").asString());
        assertEquals("default", this.asked(0).path("fallbacks").asString());
        assertTrue(this.asked(0).path("tools").isEmpty());
    }

    /* What it says before it reads a page isn't the answer */
    @Test
    void usesTheWeb() throws Exception
    {
        this.answers.add(message("pause_turn", text("Let me look"), Map.of("type", "server_tool_use", "id", "w-1", "name", "web_search", "input", Map.of("query", "rain"))));
        this.answers.add(message("end_turn", Map.of("type", "web_search_tool_result", "tool_use_id", "w-1", "content", List.of()), text("Found nothing")));
        assertEquals("Found nothing", ((AnthropicModel) this.model).withWeb("meteo.example.org").answer(asking(AgentProperties.DEFAULT)));

        assertEquals("[\"web_search\",\"web_fetch\"]", JSON.writeValueAsString(this.asked(0).path("tools").valueStream().map(tool -> tool.path("name")).toList()));
        assertEquals("meteo.example.org", this.asked(0).at("/tools/0/allowed_domains/0").asString());
        /* It goes on from where it paused */
        assertEquals("assistant", this.asked(1).at("/messages/1/role").asString());

        this.answers.add(this.says("Fine"));
        ((AnthropicModel) this.model).withWeb().answer(asking(AgentProperties.DEFAULT));
        assertTrue(this.asked(2).at("/tools/0/allowed_domains").isMissingNode());
    }

    @Test
    void answersInJson() throws Exception
    {
        /* Another model started again */
        this.answers.add(message("end_turn", text("{\"cit"), text("{\"city\":\"Brest\"}")));
        assertEquals("{\"city\":\"Brest\"}", this.model.answer(askingFor(AgentField.of("city", Type.TEXT, "Where"))));
        assertEquals("json_schema", this.asked(0).at("/output_config/format/type").asString());
        assertEquals("[\"city\"]", this.asked(0).at("/output_config/format/schema/required").toString());

        this.answers.add(message("schema_enforcement_failed"));
        assertTrue(this.failure(AgentProperties.DEFAULT).startsWith("The answer doesn't have the fields"));
    }

    @Override
    protected String path()
    {
        return "/v1/messages";
    }

    @Override
    protected AgentModel open(Duration timeout)
    {
        return new AnthropicModel(AnthropicOkHttpClient.builder().apiKey("a key").baseUrl(this.web.uri("").toString()).timeout(timeout).maxRetries(0).build(), "claude-opus-5-6");
    }

    @Override
    protected String says(String text)
    {
        return message("end_turn", text(text));
    }

    @Override
    protected String calls(String tool, String input)
    {
        return message("tool_use", Map.of("type", "tool_use", "id", "t-1", "name", tool, "input", JSON.readTree(input)));
    }

    @Override
    protected String stopsAt(Stop stop)
    {
        return switch (stop) {
            case LENGTH -> message("max_tokens", text("It is"));
            case REFUSAL -> message("refusal").replace("\"stop_sequence\":null", "\"stop_details\":{\"type\":\"refusal\",\"category\":\"cyber\",\"explanation\":\"not this\"},\"stop_sequence\":null");
        };
    }

    @Override
    protected String inParts(JsonNode answer)
    {
        var start = ((ObjectNode) answer.deepCopy()).putNull("stop_reason");
        start.putArray("content");
        var events = new StringBuilder(event("message_start", Map.of("message", start)));
        int index = 0;
        for (var part : answer.path("content"))
        {
            var text = part.path("text").asString("");
            var isText = part.path("type").asString().equals("text");
            events.append(event("content_block_start", Map.of("index", index, "content_block", isText ? text("") : part)));
            for (var piece : isText ? pieces(text) : List.<String>of())
                events.append(event("content_block_delta", Map.of("index", index, "delta", Map.of("type", "text_delta", "text", piece))));
            events.append(event("content_block_stop", Map.of("index", index++)));
        }
        var end = JSON.createObjectNode().put("stop_reason", answer.path("stop_reason").asString()).putNull("stop_sequence");
        if (answer.has("stop_details"))
            end.set("stop_details", answer.get("stop_details"));
        return events + event("message_delta", Map.of("delta", end, "usage", Map.of("output_tokens", 2))) + event("message_stop", Map.of());
    }

    private static String event(String type, Map<String, Object> more)
    {
        var event = (ObjectNode) JSON.valueToTree(more);
        return "event: " + type + "\ndata: " + event.put("type", type) + "\n\n";
    }

    @Override
    protected String toldByTool(JsonNode request)
    {
        return request.at("/messages/2/content/0/content").asString();
    }

    private static Map<String, Object> text(String text)
    {
        return Map.of("type", "text", "text", text);
    }

    @SafeVarargs
    private static String message(String reason, Map<String, Object>... parts)
    {
        return "{\"id\":\"m\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-opus-5-6\",\"content\":" + JSON.writeValueAsString(parts)
            + ",\"stop_reason\":\"" + reason + "\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":1000,\"output_tokens\":20}}";
    }
}
