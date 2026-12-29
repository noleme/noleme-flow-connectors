package com.noleme.flow.playground.engine.look;

import io.smallrye.config.ConfigMapping;

import java.time.Duration;

/** How much is read at an address of the web, and shown of it. What each one is for is in application.yaml. */
@ConfigMapping(prefix = "playground.mcp.look")
public interface LookProperties
{
    Duration timeout();
    int maxBytes();
    int maxCharacters();
}
