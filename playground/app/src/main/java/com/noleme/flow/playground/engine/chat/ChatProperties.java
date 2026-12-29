package com.noleme.flow.playground.engine.chat;

import com.noleme.flow.connect.agent.AgentProperties.Effort;
import io.smallrye.config.ConfigMapping;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/** Who answers in the chat, and how. What each one is for is in application.yaml. */
@ConfigMapping(prefix = "playground.chat")
public interface ChatProperties
{
    /** One of the models. */
    String model();
    /** All that they take, such as {@code claude-code.provider}. */
    Map<String, String> models();
    Optional<Effort> effort();
    String instructions();
    Duration timeout();
    Duration toolTimeout();
    int maxTokens();
    Duration idleTimeout();
}
