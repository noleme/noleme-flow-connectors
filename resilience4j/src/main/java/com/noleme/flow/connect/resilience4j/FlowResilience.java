package com.noleme.flow.connect.resilience4j;

import com.noleme.flow.Wrapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import org.slf4j.MDC;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Calls a step through resilience4j: {@code uri.pipe(FlowHttp.getBytes(client)).with(FlowResilience.retry(retry))}.
 * <p>
 * Contrary to {@code retry::executeCallable} and its equivalents, a run that is being stopped ends there: it isn't tried again,
 * nor counted as a failure. What each of them does otherwise is up to its own configuration.
 * <p>
 * They stack up, each one around those before it, and usually in this order: {@code limit}, {@code breaker}, {@code retry}.
 */
public final class FlowResilience
{
    private FlowResilience() {}

    /**
     * Calls the step again after a failure, on the same thread.
     */
    public static Wrapper retry(Retry retry)
    {
        /* As Retry.decorateCallable, which would try again after an InterruptedException */
        return step -> {
            var context = retry.context();
            while (true)
            {
                try {
                    var value = step.call();
                    if (!context.onResult(value))
                    {
                        context.onComplete();
                        return value;
                    }
                }
                catch (Exception e) {
                    if (isStopped(e))
                        throw e;
                    context.onError(e);
                }
            }
        };
    }

    /**
     * Stops calling a step that keeps failing, for a while: it then fails at once.
     */
    public static Wrapper breaker(CircuitBreaker breaker)
    {
        /* As CircuitBreaker.decorateCallable, which would count an InterruptedException as a failure */
        return step -> {
            breaker.acquirePermission();
            long start = breaker.getCurrentTimestamp();
            try {
                var value = step.call();
                breaker.onResult(breaker.getCurrentTimestamp() - start, breaker.getTimestampUnit(), value);
                return value;
            }
            catch (Exception e) {
                if (isStopped(e))
                    breaker.releasePermission();
                else
                    breaker.onError(breaker.getCurrentTimestamp() - start, breaker.getTimestampUnit(), e);
                throw e;
            }
        };
    }

    /**
     * Gives up on the step after some time, and interrupts it. It runs on a virtual thread, with the same MDC.
     * <p>
     * An actor that ignores the interrupt goes on by itself, possibly beside its next attempt, or after the end of the run.
     */
    public static Wrapper limit(TimeLimiter limiter)
    {
        return step -> {
            var attempt = new FutureTask<>(withSameMdc(step));
            try {
                return limiter.executeFutureSupplier(() -> {
                    Thread.startVirtualThread(attempt);
                    return attempt;
                });
            }
            catch (InterruptedException e) {
                attempt.cancel(true);
                throw e;
            }
        };
    }

    /* Some report an interrupt as another exception, and leave the thread interrupted, e.g. a response of the JDK's HttpClient */
    private static boolean isStopped(Exception e)
    {
        return e instanceof InterruptedException || Thread.currentThread().isInterrupted();
    }

    private static Callable<Object> withSameMdc(Callable<Object> step)
    {
        var mdc = MDC.getCopyOfContextMap();
        if (mdc == null)
            return step;
        return () -> {
            MDC.setContextMap(mdc);
            return step.call();
        };
    }
}
