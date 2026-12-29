package com.noleme.flow.playground.engine.activation;

import io.smallrye.config.ConfigMapping;

import java.time.Duration;

/** What is kept of the runs. What each one is for is in application.yaml. */
@ConfigMapping(prefix = "playground.history")
public interface HistoryProperties
{
    int maxRuns();
    Duration cleaningInterval();
    int maxLogLines();
    int maxFailures();
    int maxItems();
    int maxCharts();
    int maxBytes();
    Duration metricsRetention();
}
