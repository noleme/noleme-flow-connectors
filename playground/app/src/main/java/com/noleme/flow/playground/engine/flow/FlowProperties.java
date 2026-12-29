package com.noleme.flow.playground.engine.flow;

import io.smallrye.config.ConfigMapping;


/** What flows can ask for, and how many stay in memory. What each one is for is in application.yaml. */
@ConfigMapping(prefix = "playground.flows")
public interface FlowProperties
{
    int maxParallelism();
}
