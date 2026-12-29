package com.noleme.flow.playground.engine.endpoint;

import io.smallrye.config.ConfigMapping;

import java.time.Duration;

/** How the calls of flows run. What each one is for is in application.yaml. */
@ConfigMapping(prefix = "playground.endpoints")
public interface EndpointProperties
{
    Duration timeout();
    int maxConcurrentCalls();
    Duration idleTimeout();
    long cacheMaxBytes();
}
