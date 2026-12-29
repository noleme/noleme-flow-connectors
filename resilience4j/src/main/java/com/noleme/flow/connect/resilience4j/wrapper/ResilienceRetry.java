package com.noleme.flow.connect.resilience4j.wrapper;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.resilience4j.FlowResilience;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Callable;

/**
 * Calls a step again after a failure, and waits longer each time.
 */
public final class ResilienceRetry implements Wrapper
{
    private final Wrapper retry;

    private static final Logger logger = LoggerFactory.getLogger(ResilienceRetry.class);

    public ResilienceRetry(
        @JsonPropertyDescription("How many attempts to make, including the first one") @JsonProperty(defaultValue = "3") @Limits(min = 2, max = 20) int attempts,
        @JsonPropertyDescription("About how long to wait before the second attempt") @JsonProperty(defaultValue = "PT0.5S") Duration pause,
        @JsonPropertyDescription("How much longer each wait is than the previous one: `2` doubles it") @JsonProperty(defaultValue = "2") @Limits(min = 1, max = 10) double slower
    )
    {
        var retry = Retry.of("step", RetryConfig.custom()
            .maxAttempts(attempts)
            .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(pause, slower))
            /* The breaker won't have closed by the next attempt */
            .ignoreExceptions(CallNotPermittedException.class)
            .build()
        );
        retry.getEventPublisher().onRetry(event -> logger.warn("Attempt {} failed, the next one is in {} ms: {}", event.getNumberOfRetryAttempts(), event.getWaitInterval().toMillis(), String.valueOf(event.getLastThrowable())));
        this.retry = FlowResilience.retry(retry);
    }

    @Override
    public Object call(Callable<Object> step) throws Exception
    {
        return this.retry.call(step);
    }
}
