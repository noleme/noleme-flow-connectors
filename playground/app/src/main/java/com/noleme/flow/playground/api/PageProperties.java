package com.noleme.flow.playground.api;

import io.smallrye.config.ConfigMapping;

import java.time.Duration;

/** How much the page gets at a time, and how often. What each one is for is in application.yaml. */
@ConfigMapping(prefix = "playground.page")
interface PageProperties
{
    Duration runRefresh();
    Duration resultRefresh();
    int metricsSumMaxSize();
}
