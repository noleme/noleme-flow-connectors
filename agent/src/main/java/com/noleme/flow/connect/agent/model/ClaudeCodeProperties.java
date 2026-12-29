package com.noleme.flow.connect.agent.model;

import java.time.Duration;

/**
 * How Claude Code is run.
 *
 * @param command its name if it's on the path of this machine, or where it is
 * @param timeout for a whole answer, with all of its turns
 * @param longestReason how many characters to show of what the command writes when it fails
 */
public record ClaudeCodeProperties(String command, Duration timeout, int longestReason)
{
    public static final ClaudeCodeProperties DEFAULT = new ClaudeCodeProperties("claude", Duration.ofMinutes(10), 500);

    public ClaudeCodeProperties
    {
        if (!timeout.isPositive())
            throw new IllegalArgumentException("timeout has to be more than nothing");
    }

    /** The same, with another time limit. */
    public ClaudeCodeProperties within(Duration timeout)
    {
        return new ClaudeCodeProperties(this.command, timeout, this.longestReason);
    }
}
