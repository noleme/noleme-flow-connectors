package com.noleme.flow.connect.agent.model;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Where an API in the format of OpenAI is, and what is specific to it.
 *
 * @param base what comes before {@code /chat/completions}
 * @param limit how it is told the longest answer
 * @param timeout for a whole answer of the model, each time that it is asked
 * @param attempts how many times to ask when it's too busy
 * @param pause before asking again if the API doesn't tell how long to wait. It doubles each time
 * @param longestPause whatever the API tells
 * @param longestReason how many characters to show of the reason when a request is refused
 */
public record OpenAiProperties(URI base, Limit limit, Duration timeout, int attempts, Duration pause, Duration longestPause, int longestReason)
{
    /** The models of OpenAI that think refuse the older name, and some other servers only know that one. */
    public enum Limit { MAX_COMPLETION_TOKENS, MAX_TOKENS }

    /** OpenAI itself. */
    public static final OpenAiProperties DEFAULT = new OpenAiProperties(URI.create("https://api.openai.com/v1"), Limit.MAX_COMPLETION_TOKENS, Duration.ofMinutes(10), 3, Duration.ofSeconds(1), Duration.ofMinutes(1), 500);

    public OpenAiProperties
    {
        if (!List.of("http", "https").contains(String.valueOf(base.getScheme())))
            throw new IllegalArgumentException("base starts with http:// or https://");
        if (!timeout.isPositive() || attempts < 1)
            throw new IllegalArgumentException("timeout has to be more than nothing, and attempts is 1 or more");
    }

    /** Another server with the same format, such as {@code http://localhost:11434/v1} for Ollama. */
    public static OpenAiProperties compatible(URI base)
    {
        return new OpenAiProperties(base, Limit.MAX_TOKENS, DEFAULT.timeout, DEFAULT.attempts, DEFAULT.pause, DEFAULT.longestPause, DEFAULT.longestReason);
    }

    /** The same, at another address: a proxy. */
    public OpenAiProperties at(URI base)
    {
        return new OpenAiProperties(base, this.limit, this.timeout, this.attempts, this.pause, this.longestPause, this.longestReason);
    }

    /** The same, with other limits. */
    public OpenAiProperties within(Duration timeout, int attempts)
    {
        return new OpenAiProperties(this.base, this.limit, timeout, attempts, this.pause, this.longestPause, this.longestReason);
    }
}
