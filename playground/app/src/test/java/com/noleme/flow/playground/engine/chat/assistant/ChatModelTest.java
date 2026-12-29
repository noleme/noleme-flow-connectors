package com.noleme.flow.playground.engine.chat.assistant;

import com.noleme.flow.connect.agent.provider.Anthropic;
import com.noleme.flow.connect.agent.provider.ClaudeCode;
import com.noleme.flow.connect.agent.provider.Compatible;
import com.noleme.flow.connect.agent.provider.Provider;
import com.noleme.flow.playground.TestProperties;
import com.noleme.flow.playground.engine.chat.ChatProperties;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatModelTest
{
    @Test
    void theOnesOfTheApplicationCanBeChosen()
    {
        assertEquals(new ClaudeCode(Optional.of("claude-opus-5-6"), true, Duration.ofHours(1)), of(Map.of()));
        assertTrue(of(Map.of("playground.chat.model", "anthropic")) instanceof Anthropic(var name, var key, var web, _, _, _, _) && name.equals("claude-opus-5-6") && key.secret().equals("ANTHROPIC_API_KEY") && web);
        assertEquals(new ClaudeCode(Optional.of("claude-sonnet-5-6"), true, Duration.ofHours(1)), of(Map.of("playground.chat.models.claude-code.name", "claude-sonnet-5-6")));
    }

    @Test
    void anotherOneCanBeAdded()
    {
        assertEquals(new Compatible("qwen3", URI.create("http://localhost:11434/v1"), Optional.empty(), Duration.ofMinutes(10), 3), of(Map.of(
            "playground.chat.model", "ollama",
            "playground.chat.models.ollama.provider", "COMPATIBLE",
            "playground.chat.models.ollama.base", "http://localhost:11434/v1",
            "playground.chat.models.ollama.name", "qwen3"
        )));
    }

    @Test
    void tellsWhatIsWrong()
    {
        assertEquals("playground.chat.model is claude-opus-5-6, which isn't in playground.chat.models. There is anthropic, claude-code", failure(Map.of("playground.chat.model", "claude-opus-5-6")));
        assertEquals("playground.chat.models.mine can't be used: model.key: is missing", failure(Map.of("playground.chat.model", "mine", "playground.chat.models.mine.provider", "OPENAI", "playground.chat.models.mine.name", "a-model")));
    }

    private static String failure(Map<String, String> changed)
    {
        return assertThrows(IllegalStateException.class, () -> of(changed)).getMessage();
    }

    private static Provider of(Map<String, String> changed)
    {
        return ChatModel.of(TestProperties.of(ChatProperties.class, changed));
    }
}
