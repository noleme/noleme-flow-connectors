package com.noleme.flow.connect.resilience4j.wrapper;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.resilience4j.FlowResilience;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;

import java.time.Duration;
import java.util.concurrent.Callable;

/**
 * Fails a step that takes longer than a given time.
 */
public final class ResilienceLimit implements Wrapper
{
    private final Wrapper limit;

    public ResilienceLimit(@JsonPropertyDescription("The time limit, such as `PT10S`. If the step is tried again, it applies to each attempt") Duration after)
    {
        this.limit = FlowResilience.limit(TimeLimiter.of("step", TimeLimiterConfig.custom().timeoutDuration(after).cancelRunningFuture(true).build()));
    }

    @Override
    public Object call(Callable<Object> step) throws Exception
    {
        return this.limit.call(step);
    }
}
