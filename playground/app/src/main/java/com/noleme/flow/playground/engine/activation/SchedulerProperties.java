package com.noleme.flow.playground.engine.activation;

import io.smallrye.config.ConfigMapping;

import java.time.Duration;

/** How flows run. What each one is for is in application.yaml. */
@ConfigMapping(prefix = "playground.scheduler")
public interface SchedulerProperties
{
    Duration timeout();
    Duration endTimeout();
    int maxConcurrentRuns();

    int maxConcurrentScheduledRuns();
    Duration restartDelay();
    Duration restartMaxDelay();
    int maxConcurrentSteps();
    Duration logWriteInterval();
    Duration metricsWriteInterval();
}
