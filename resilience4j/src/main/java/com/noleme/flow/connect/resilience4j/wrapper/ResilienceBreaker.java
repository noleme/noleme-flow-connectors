package com.noleme.flow.connect.resilience4j.wrapper;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.resilience4j.FlowResilience;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Callable;

/**
 * Stops calling a step that keeps failing, for a while. It counts the calls of the steps that it is given to.
 */
public final class ResilienceBreaker implements Wrapper
{
    private final Wrapper breaker;

    private static final Logger logger = LoggerFactory.getLogger(ResilienceBreaker.class);

    public ResilienceBreaker(
        @JsonPropertyDescription("How many of the latest calls to look at. The step is always called until there are that many") @JsonProperty(defaultValue = "20") @Limits(min = 2, max = 1000) int calls,
        @JsonPropertyDescription("The percentage of these calls that have to fail for the breaker to stop calling the step") @JsonProperty(defaultValue = "50") @Limits(min = 1, max = 100) int failures,
        @JsonPropertyDescription("How long the step then fails immediately, before it is called again") @JsonProperty(defaultValue = "PT30S") Duration pause
    )
    {
        var breaker = CircuitBreaker.of("step", CircuitBreakerConfig.custom()
            .slidingWindowSize(calls)
            .minimumNumberOfCalls(calls)
            .failureRateThreshold(failures)
            .waitDurationInOpenState(pause)
            .build()
        );
        breaker.getEventPublisher().onStateTransition(event -> logger.warn("The breaker is {}", event.getStateTransition().getToState().name().toLowerCase().replace('_', ' ')));
        this.breaker = FlowResilience.breaker(breaker);
    }

    @Override
    public Object call(Callable<Object> step) throws Exception
    {
        return this.breaker.call(step);
    }
}
