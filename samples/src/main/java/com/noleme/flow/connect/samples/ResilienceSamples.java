package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.FlowHttp;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.resilience4j.FlowResilience;
import com.noleme.flow.io.output.Recipient;
import dev.failsafe.FailsafeException;
import dev.failsafe.FailsafeExecutor;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;

final class ResilienceSamples
{
    private ResilienceSamples() {}

    /**
     * Asks an API for each order, an API which may be slow, or down.
     */
    static Recipient<Collection<Order>> ask(HttpClient client, List<URI> orders, TimeLimiter limiter, CircuitBreaker breaker, Retry retry)
    {
        return Flow.stream(() -> new IterableGenerator<>(orders)).setMaxParallelism(4)
            .pipe(FlowHttp.getBytes(client)) // opens the response and reads it, as a single step
                .with(FlowResilience.limit(limiter))
                .with(FlowResilience.breaker(breaker))
                .with(FlowResilience.retry(retry))
            .pipe(FlowJson.parseBytes(Order.class))
            .accumulate()
            .collect()
        ;
    }

    /**
     * Four attempts, with a longer wait before each one.
     */
    static Retry patient()
    {
        return Retry.of("orders", RetryConfig.custom()
            .maxAttempts(4)
            .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(Duration.ofMillis(100), 2))
            .ignoreExceptions(CallNotPermittedException.class) // the breaker is open, and won't have closed by the next attempt
            .build()
        );
    }

    /**
     * Downloads large files, each attempt with a response of its own.
     */
    static Recipient<Collection<Path>> download(HttpClient client, List<URI> uris, Path directory, Retry retry)
    {
        var get = FlowHttp.get(client);
        var target = FlowFile.within(directory);
        var write = FlowFile.writeStream();

        return Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(4)
            .pipe(uri -> {
                try (var response = get.transform(uri)) {
                    return write.transform(response, target.transform(uri.getPath().substring(1)));
                }
            }).with(FlowResilience.retry(retry))
            .accumulate()
            .collect()
        ;
    }

    /**
     * Reads a file when the API is still down after all attempts.
     */
    static Recipient<Order[]> withBackup(HttpClient client, URI orders, Path backup, TimeLimiter limiter, Retry retry)
    {
        var resilient = FlowResilience.limit(limiter).andThen(FlowResilience.retry(retry)); // for several steps to share

        var answer = Flow.from(() -> orders).pipe(FlowHttp.getBytes(client)).with(resilient);
        var saved = answer.failures().pipe(letter -> {
            System.err.println("using the backup: " + letter.cause().getMessage());
            return Files.readAllBytes(backup);
        });

        return answer.or(saved)
            .pipe(FlowJson.parseBytes(Order[].class))
            .collect()
        ;
    }

    /**
     * Asks no more often than an API allows, attempts included.
     */
    static Recipient<Collection<byte[]>> notTooOften(HttpClient client, List<URI> uris, RateLimiter rate, Retry retry)
    {
        return Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(4)
            .pipe(FlowHttp.getBytes(client))
                .with(rate::executeCallable)
                .with(FlowResilience.retry(retry))
            .accumulate()
            .collect()
        ;
    }

    record Export(String status) {}

    /**
     * Waits for an export to be ready, by asking again until it is.
     */
    static Recipient<Export> untilReady(HttpClient client, URI export)
    {
        var get = FlowHttp.getBytes(client);
        var parse = FlowJson.parseBytes(Export.class);
        var retry = Retry.of("export", RetryConfig.custom()
            .maxAttempts(100)
            .waitDuration(Duration.ofMillis(200))
            .retryOnResult(result -> result instanceof Export(var status) && status.equals("pending"))
            .failAfterMaxAttempts(true) // otherwise, the last result goes on even if it is still pending
            .build()
        );
        return Flow.from(() -> export)
            .pipe(uri -> parse.transform(get.transform(uri))).with(FlowResilience.retry(retry))
            .collect()
        ;
    }

    /**
     * The same hook, with Failsafe.
     */
    static Wrapper through(FailsafeExecutor<Object> failsafe)
    {
        return step -> {
            try {
                return failsafe.get(step::call);
            }
            /* It wraps checked exceptions, this gives back the one of the step */
            catch (FailsafeException e) {
                throw e.getCause() instanceof Exception cause ? cause : e;
            }
        };
    }
}
