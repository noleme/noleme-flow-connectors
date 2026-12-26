package com.noleme.flow.connect.resilience4j;

import com.noleme.flow.Flow;
import com.noleme.flow.Wrapper;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.interruption.InterruptionException;
import com.noleme.flow.node.Node;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.internal.TimeLimiterImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.MDC;
import org.slf4j.spi.MDCAdapter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/* What waits here waits for ever, unless it is interrupted or let go: the timeout is for a test that would hang */
@Timeout(60)
class FlowResilienceTest
{
    private static final Duration FOR_EVER = Duration.ofHours(1);

    private final AtomicInteger calls = new AtomicInteger();
    private final Queue<Object> told = new ConcurrentLinkedQueue<>();
    private final Queue<Thread> threads = new ConcurrentLinkedQueue<>();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch released = new CountDownLatch(1);
    /* One for each attempt that waits */
    private final Semaphore waiting = new Semaphore(0);

    @ParameterizedTest @EnumSource
    void retryUntilItWorks(Runner runner) throws Exception
    {
        var retry = retry(3, Duration.ofMillis(1));
        var value = Flow.from(() -> "a").pipe(this.failing(2)).with(FlowResilience.retry(retry)).collect();

        assertEquals("a", runner.run(value).get(value));
        assertEquals(3, this.calls.get());
        assertEquals(1, retry.getMetrics().getNumberOfSuccessfulCallsWithRetryAttempt());
    }

    @ParameterizedTest @EnumSource
    void retryGivesUp(Runner runner) throws Exception
    {
        var wrapper = FlowResilience.retry(retry(3, Duration.ofMillis(1)));
        var error = assertThrows(RunException.class, () -> runner.run(Flow.from(() -> "a").pipe(this.failing(9)).with(wrapper)));
        assertEquals("refused 3", error.getCause().getMessage());

        this.calls.set(0);
        var value = Flow.from(() -> "a").pipe(this.failing(9)).with(wrapper).nonFatal(letter -> this.told.add(letter.value() + ": " + letter.cause().getMessage())).orElse(() -> "backup").collect();
        assertEquals("backup", runner.run(value).get(value));
        assertEquals(List.of("a: refused 3"), List.copyOf(this.told));
    }

    @ParameterizedTest @EnumSource
    void retryOnAResult(Runner runner) throws Exception
    {
        var retry = Retry.of("pending", RetryConfig.custom()
            .maxAttempts(5)
            .waitDuration(Duration.ofMillis(1))
            .retryOnResult(result -> result instanceof Integer attempt && attempt < 3)
            .build()
        );
        var value = Flow.from(this.calls::incrementAndGet).with(FlowResilience.retry(retry)).collect();
        assertEquals(3, runner.run(value).get(value));

        /* The last result is given as is, unless the configuration says to fail */
        this.calls.set(-10);
        assertEquals(-5, runner.run(value).get(value));

        var failing = Retry.of("failing", RetryConfig.from(retry.getRetryConfig()).failAfterMaxAttempts(true).build());
        this.calls.set(-10);
        assertThrows(RunException.class, () -> runner.run(Flow.from(this.calls::incrementAndGet).with(FlowResilience.retry(failing))));
        assertEquals(-5, this.calls.get());
    }

    @ParameterizedTest @EnumSource
    void itemsOfAStreamKeepTheirOrder(Runner runner) throws Exception
    {
        var items = IntStream.range(0, 200).boxed().toList();
        var attempts = new ConcurrentHashMap<Integer, Integer>();
        var all = Flow.stream(() -> new IterableGenerator<>(items)).setMaxParallelism(8)
            .pipe(i -> {
                if (attempts.merge(i, 1, Integer::sum) < 2 && i % 3 == 0)
                    throw new IOException("refused");
                return i;
            })
                .with(FlowResilience.limit(TimeLimiter.of(FOR_EVER)))
                .with(FlowResilience.breaker(breaker(1_000)))
                .with(FlowResilience.retry(retry(3, Duration.ofMillis(1))))
            .accumulate()
            .collect()
        ;
        assertEquals(items, List.copyOf(runner.run(all).get(all)));
        assertEquals(267, attempts.values().stream().mapToInt(Integer::intValue).sum());
    }

    @ParameterizedTest @EnumSource
    void breakerOpens(Runner runner) throws Exception
    {
        var breaker = breaker(2);
        var values = Flow.stream(() -> new IterableGenerator<>(List.of("a", "b", "c", "d")))
            .pipe(this.failing(9)).with(FlowResilience.breaker(breaker)).nonFatal(letter -> this.told.add(letter.cause().getClass()))
            .orElse(() -> "backup")
            .accumulate()
            .collect()
        ;
        assertEquals(List.of("backup", "backup", "backup", "backup"), List.copyOf(runner.run(values).get(values)));
        assertEquals(2, this.calls.get());
        assertEquals(List.of(IOException.class, IOException.class, CallNotPermittedException.class, CallNotPermittedException.class), List.copyOf(this.told));
    }

    @ParameterizedTest @EnumSource
    void theOrderOfAStack(Runner runner)
    {
        /* Each attempt goes through the breaker */
        var inner = breaker(10);
        assertThrows(RunException.class, () -> runner.run(Flow.from(() -> "a").pipe(this.failing(9))
            .with(FlowResilience.breaker(inner))
            .with(FlowResilience.retry(retry(3, Duration.ofMillis(1))))
        ));
        assertEquals(3, inner.getMetrics().getNumberOfFailedCalls());

        /* All of them count as one, stacked the other way */
        var outer = breaker(10);
        assertThrows(RunException.class, () -> runner.run(Flow.from(() -> "a").pipe(this.failing(9))
            .with(FlowResilience.retry(retry(3, Duration.ofMillis(1))).andThen(FlowResilience.breaker(outer)))
        ));
        assertEquals(1, outer.getMetrics().getNumberOfFailedCalls());
    }

    @ParameterizedTest @EnumSource
    void limitOfEachAttempt(Runner runner) throws Exception
    {
        var breaker = breaker(10);
        var error = assertThrows(RunException.class, () -> runner.run(Flow.from(() -> "a").pipe(this::waitForEver)
            .with(FlowResilience.limit(this.onceItWaits()))
            .with(FlowResilience.breaker(breaker))
            .with(FlowResilience.retry(retry(3, Duration.ofMillis(1))))
        ));
        assertInstanceOf(TimeoutException.class, error.getCause());
        this.waitForAttempts();
        assertEquals(3, this.calls.get());
        assertEquals(3, breaker.getMetrics().getNumberOfFailedCalls());
        assertEquals(List.of("interrupted", "interrupted", "interrupted"), List.copyOf(this.told));
    }

    /* The retry is what the limit interrupts: it ends too */
    @ParameterizedTest @EnumSource
    void limitOfAllAttempts(Runner runner) throws Exception
    {
        var error = assertThrows(RunException.class, () -> runner.run(Flow.from(() -> "a").pipe(this::waitForEver)
            .with(FlowResilience.retry(retry(3, Duration.ofMillis(1))))
            .with(FlowResilience.limit(this.onceItWaits()))
        ));
        assertInstanceOf(TimeoutException.class, error.getCause());
        this.waitForAttempts();
        assertEquals(1, this.calls.get());
    }

    /* The limit is exact, and the actor goes on by itself, beside its next attempt */
    @ParameterizedTest @EnumSource
    void anActorThatIgnoresItsLimit(Runner runner) throws Exception
    {
        var value = Flow.from(() -> "a").pipe(a -> {
            if (this.calls.incrementAndGet() == 1)
                this.ignoreInterrupts();
            this.told.add("ended");
            return a;
        })
            .with(FlowResilience.limit(this.onceItWaits()))
            .with(FlowResilience.retry(retry(2, Duration.ofMillis(1))))
            .collect()
        ;
        assertEquals("a", runner.run(value).get(value));
        assertEquals(2, this.calls.get());
        assertEquals(1, this.told.size(), "the first attempt still runs");

        this.released.countDown();
        this.waitForAttempts();
        assertEquals(2, this.told.size());
    }

    @ParameterizedTest @EnumSource
    void failuresUnderALimitAreTheActorsOwn(Runner runner)
    {
        var error = assertThrows(RunException.class, () -> runner.run(Flow.from(() -> "a").pipe(this.failing(9)).with(FlowResilience.limit(TimeLimiter.of(FOR_EVER)))));
        assertEquals("refused 1", assertInstanceOf(IOException.class, error.getCause()).getMessage());
    }

    @ParameterizedTest @EnumSource
    void whatIsOpenedUnderALimitIsClosed(Runner runner) throws Exception
    {
        var opened = new Opened();
        var opener = opened.counting((String a) -> {
            if (this.calls.incrementAndGet() == 1)
                this.ignoreInterrupts();
            return new ByteArrayInputStream(a.getBytes());
        });
        var value = Flow.from(() -> "a")
            .open(opener).with(FlowResilience.limit(this.onceItWaits()).andThen(FlowResilience.retry(retry(2, Duration.ofMillis(1)))))
            .pipe(in -> new String(in.readAllBytes()) + opened.stillOpen())
            .collect()
        ;
        assertEquals("a1", runner.run(value).get(value));
        assertEquals(0, opened.stillOpen());

        /* The first one comes once the run is over */
        this.released.countDown();
        this.waitForAttempts();
        assertEquals(2, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    /* Why opening and reading have to be a single step */
    @ParameterizedTest @EnumSource
    void aRetryReadsOnFromWhereItFailed(Runner runner) throws Exception
    {
        var read = FlowResilience.retry(retry(2, Duration.ofMillis(1)));
        var value = Flow.from(() -> "0123456789").open(FlowResilienceTest::cutOnce).pipe(in -> new String(in.readAllBytes())).with(read).collect();
        assertEquals("56789", runner.run(value).get(value));
    }

    /* It isn't a failure, nor a result that the predicates of a configuration know about */
    @ParameterizedTest @EnumSource
    void aSkipIsNotTriedAgain(Runner runner) throws Exception
    {
        var breaker = breaker(10);
        var retry = Retry.of("negative", RetryConfig.custom().maxAttempts(3).retryOnResult(result -> result instanceof Integer i && i < 0).build());
        var value = Flow.from(() -> 1)
            .pipe(_ -> {
                this.calls.incrementAndGet();
                throw InterruptionException.interrupt();
            })
                .with(FlowResilience.limit(TimeLimiter.of(FOR_EVER)))
                .with(FlowResilience.breaker(breaker))
                .with(FlowResilience.retry(retry))
                .nonFatal(this.told::add)
            .orElse(() -> 2)
            .collect()
        ;
        assertEquals(2, runner.run(value).get(value));
        assertEquals(1, this.calls.get());
        assertEquals(0, breaker.getMetrics().getNumberOfFailedCalls());
        assertTrue(this.told.isEmpty());
    }

    @ParameterizedTest @EnumSource
    void stoppedDuringAnAttempt(Runner runner) throws Exception
    {
        var breaker = breaker(10);
        var retry = retry(3, Duration.ofMillis(1));
        this.stop(runner, this.started, this.waitingOnce(FlowResilience.breaker(breaker).andThen(FlowResilience.retry(retry))));

        assertEquals(1, this.calls.get());
        assertEquals(0, breaker.getMetrics().getNumberOfBufferedCalls());
        assertNotCounted(retry);
    }

    @ParameterizedTest @EnumSource
    void stoppedUnderALimit(Runner runner) throws Exception
    {
        var breaker = breaker(10);
        var retry = retry(3, Duration.ofMillis(1));
        this.stop(runner, this.started, this.waitingOnce(FlowResilience.limit(TimeLimiter.of(FOR_EVER)).andThen(FlowResilience.breaker(breaker)).andThen(FlowResilience.retry(retry))));

        this.waitForAttempts();
        assertEquals(1, this.calls.get());
        assertEquals(List.of("interrupted"), List.copyOf(this.told));
        assertEquals(0, breaker.getMetrics().getNumberOfBufferedCalls());
        assertNotCounted(retry);
    }

    @ParameterizedTest @EnumSource
    void stoppedBetweenTwoAttempts(Runner runner) throws Exception
    {
        var retry = retry(3, FOR_EVER);
        retry.getEventPublisher().onRetry(_ -> this.started.countDown());
        this.stop(runner, this.started, Flow.from(() -> "a").pipe(this.failing(9)).with(FlowResilience.retry(retry)).nonFatal(this.told::add));

        assertEquals(1, this.calls.get());
        assertTrue(this.told.isEmpty());
    }

    /* As a response of the JDK's HttpClient does: the exception doesn't say it, the thread does */
    @ParameterizedTest @EnumSource
    void stoppedWithAnotherException(Runner runner) throws Exception
    {
        var breaker = breaker(10);
        var retry = retry(3, Duration.ofMillis(1));
        this.stop(runner, this.started, Flow.from(() -> "a").pipe(a -> {
            try {
                return this.waitForEver(a);
            }
            catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                throw new IOException("closed");
            }
        }).with(FlowResilience.breaker(breaker)).with(FlowResilience.retry(retry)).nonFatal(this.told::add));

        assertEquals(1, this.calls.get());
        assertEquals(List.of("interrupted"), List.copyOf(this.told));
        assertEquals(0, breaker.getMetrics().getNumberOfBufferedCalls());
        assertNotCounted(retry);
    }

    /* Nothing tells it from a failure, except for what waits for the actor on the thread of the run */
    @ParameterizedTest @EnumSource
    void stoppedWithALostInterrupt(Runner runner) throws Exception
    {
        var retry = retry(3, Duration.ofMillis(1));
        this.stop(runner, this.started, Flow.from(() -> "a").pipe(a -> {
            if (this.calls.get() > 0)
                return "again " + this.calls.incrementAndGet();
            try {
                return this.waitForEver(a);
            }
            catch (InterruptedException _) {
                throw new IllegalStateException("something went wrong");
            }
        }).with(FlowResilience.limit(TimeLimiter.of(FOR_EVER))).with(FlowResilience.retry(retry)).nonFatal(this.told::add));

        this.waitForAttempts();
        assertEquals(1, this.calls.get());
        assertEquals(List.of("interrupted"), List.copyOf(this.told));
        assertNotCounted(retry);
    }

    /* Half-open, it only lets one call through: a stopped one has to give its place back, or it would refuse all others for ever */
    @ParameterizedTest @EnumSource
    void aStoppedRunGivesItsPlaceBack(Runner runner) throws Exception
    {
        var breaker = breaker(1);
        breaker.transitionToOpenState();
        breaker.transitionToHalfOpenState();
        this.stop(runner, this.started, this.waitingOnce(FlowResilience.breaker(breaker)));
        assertEquals(CircuitBreaker.State.HALF_OPEN, breaker.getState());

        runner.run(Flow.from(() -> "a").with(FlowResilience.breaker(breaker)));
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    @Test
    void theMdcFollowsTheStep() throws Exception
    {
        var limit = FlowResilience.limit(TimeLimiter.of(FOR_EVER));
        assertNull(limit.call(MDC::getCopyOfContextMap));

        /* slf4j-simple has no MDC: this one is a map per thread */
        var maps = new ThreadLocal<Object>();
        var adapter = (MDCAdapter) Proxy.newProxyInstance(MDCAdapter.class.getClassLoader(), new Class<?>[]{MDCAdapter.class}, (_, method, arguments) -> {
            if (method.getName().equals("setContextMap"))
                maps.set(arguments[0]);
            return method.getName().equals("getCopyOfContextMap") ? maps.get() : null;
        });
        var field = MDC.class.getDeclaredField("MDC_ADAPTER");
        field.setAccessible(true);
        var previous = field.get(null);
        field.set(null, adapter);
        try {
            MDC.setContextMap(Map.of("order", "1"));
            assertEquals(Map.of("order", "1"), limit.call(MDC::getCopyOfContextMap));
        }
        finally {
            field.set(null, previous);
        }
    }

    private static Retry retry(int attempts, Duration wait)
    {
        return Retry.of("retry", RetryConfig.custom().maxAttempts(attempts).waitDuration(wait).build());
    }

    /**
     * A limit that an attempt reaches by waiting, and not because the machine is slow to start it, or to end it.
     */
    private TimeLimiter onceItWaits()
    {
        return new TimeLimiterImpl("limit", TimeLimiterConfig.custom().timeoutDuration(Duration.ofMillis(1)).build()) {
            @Override
            public <T, F extends Future<T>> Callable<T> decorateFutureSupplier(Supplier<F> attempts)
            {
                return super.decorateFutureSupplier(() -> {
                    var attempt = attempts.get();
                    while (!attempt.isDone() && !FlowResilienceTest.this.waiting.tryAcquire())
                        LockSupport.parkNanos(100_000);
                    return attempt;
                });
            }
        };
    }

    /* Opens once this many calls have all failed */
    private static CircuitBreaker breaker(int calls)
    {
        return CircuitBreaker.of("breaker", CircuitBreakerConfig.custom()
            .slidingWindowSize(calls)
            .minimumNumberOfCalls(calls)
            .permittedNumberOfCallsInHalfOpenState(1)
            .failureRateThreshold(100)
            .waitDurationInOpenState(FOR_EVER)
            .build()
        );
    }

    private static void assertNotCounted(Retry retry)
    {
        var metrics = retry.getMetrics();
        assertEquals(List.of(0L, 0L, 0L, 0L), List.of(
            metrics.getNumberOfSuccessfulCallsWithoutRetryAttempt(),
            metrics.getNumberOfSuccessfulCallsWithRetryAttempt(),
            metrics.getNumberOfFailedCallsWithoutRetryAttempt(),
            metrics.getNumberOfFailedCallsWithRetryAttempt()
        ));
    }

    /**
     * Interrupts a run at a given moment, as a program that shuts down does.
     */
    private void stop(Runner runner, CountDownLatch when, Node node) throws Exception
    {
        var run = new FutureTask<>(() -> assertThrows(RunException.class, () -> runner.run(node), "the run went on to its end"));
        var thread = Thread.startVirtualThread(run);
        when.await();
        thread.interrupt();
        run.get();
    }

    /* A second call would end at once, and so would the run */
    private Node waitingOnce(Wrapper wrapper)
    {
        return Flow.from(() -> "a").pipe(a -> this.calls.get() == 0 ? this.waitForEver(a) : "again " + this.calls.incrementAndGet()).with(wrapper).nonFatal(this.told::add);
    }

    private String waitForEver(String value) throws InterruptedException
    {
        this.calls.incrementAndGet();
        this.threads.add(Thread.currentThread());
        this.waiting.release();
        this.started.countDown();
        try {
            new CountDownLatch(1).await();
            return value;
        }
        catch (InterruptedException e) {
            this.told.add("interrupted");
            throw e;
        }
    }

    private void ignoreInterrupts()
    {
        this.threads.add(Thread.currentThread());
        this.waiting.release();
        while (true)
        {
            try {
                this.released.await();
                return;
            }
            catch (InterruptedException _) {
                /* It should end, and doesn't */
            }
        }
    }

    /* Under a limit, they are threads of their own, which end after the run */
    private void waitForAttempts() throws InterruptedException
    {
        for (var thread : this.threads)
            thread.join();
    }

    private Transformer<String, String> failing(int times)
    {
        return value -> {
            int call = this.calls.incrementAndGet();
            if (call <= times)
                throw new IOException("refused " + call);
            return value;
        };
    }

    /* Drops the connection halfway, and then goes on */
    private static InputStream cutOnce(String content)
    {
        var in = new ByteArrayInputStream(content.getBytes());
        return new InputStream() {
            private boolean isCut;

            @Override
            public int read() throws IOException
            {
                if (in.available() == 5 && !this.isCut)
                {
                    this.isCut = true;
                    throw new IOException("dropped");
                }
                return in.read();
            }

            @Override
            public int read(byte[] bytes, int offset, int length) throws IOException
            {
                int next = this.read();
                if (next < 0)
                    return -1;
                bytes[offset] = (byte) next;
                return 1;
            }
        };
    }
}
