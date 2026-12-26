package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowHttp;
import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.Runner;
import com.sun.net.httpserver.HttpHandler;
import dev.failsafe.Failsafe;
import dev.failsafe.RetryPolicy;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.internal.TimeLimiterImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/* The timeout is for a test that would hang */
@Timeout(60)
class ResilienceSamplesTest
{
    private final HttpClient client = HttpClient.newHttpClient();
    private final CountDownLatch over = new CountDownLatch(1);
    private FakeWeb web;
    @TempDir
    private Path dir;

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
    }

    @AfterEach
    void stop()
    {
        this.over.countDown();
        this.client.close();
        this.web.close();
    }

    @ParameterizedTest @EnumSource
    void ask(Runner runner) throws Exception
    {
        var breaker = CircuitBreaker.ofDefaults("orders");
        var down = this.answers("/1", FakeWeb.page(503, "down"), FakeWeb.page(503, "down"), FakeWeb.page(200, new String(Orders.json(A))));
        var other = this.web.put("/2", Orders.json(B));

        var orders = ResilienceSamples.ask(this.client, List.of(down, other), TimeLimiter.of(Duration.ofSeconds(30)), breaker, ResilienceSamples.patient());
        assertEquals(List.of(A, B), List.copyOf(runner.run(orders).get(orders)));
        assertEquals(4, this.web.requests().size());
        assertEquals(2, breaker.getMetrics().getNumberOfFailedCalls());

        /* Nothing is asked once the breaker is open, nor tried again */
        breaker.transitionToOpenState();
        assertThrows(RunException.class, () -> runner.run(orders));
        assertEquals(4, this.web.requests().size());
    }

    @ParameterizedTest @EnumSource
    void askWhatStalls(Runner runner) throws Exception
    {
        var breaker = CircuitBreaker.ofDefaults("orders");
        var stalls = new Semaphore(0);
        /* It starts to answer, and never ends */
        var stalled = this.answers("/1", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            stalls.release();
            this.await();
        }, FakeWeb.page(200, new String(Orders.json(A))));

        var orders = ResilienceSamples.ask(this.client, List.of(stalled), onceItStalls(stalls), breaker, ResilienceSamples.patient());
        assertEquals(List.of(A), List.copyOf(runner.run(orders).get(orders)));
        assertEquals(2, this.web.requests().size());
        assertEquals(1, breaker.getMetrics().getNumberOfFailedCalls());
    }

    @ParameterizedTest @EnumSource
    void download(Runner runner) throws Exception
    {
        var file = this.answers("/file", FakeWeb.cut(200, "0123"), FakeWeb.page(200, "0123456789"));
        var files = ResilienceSamples.download(this.client, List.of(file), this.dir, ResilienceSamples.patient());

        assertEquals(List.of(this.dir.resolve("file")), List.copyOf(runner.run(files).get(files)));
        assertEquals("0123456789", Files.readString(this.dir.resolve("file")));
    }

    @ParameterizedTest @EnumSource
    void withBackup(Runner runner) throws Exception
    {
        var backup = Files.write(this.dir.resolve("backup"), Orders.json(List.of(A, B)));
        var orders = ResilienceSamples.withBackup(this.client, this.web.uri("/down"), backup, TimeLimiter.of(Duration.ofSeconds(30)), ResilienceSamples.patient());

        assertArrayEquals(new Order[]{A, B}, runner.run(orders).get(orders));
        assertEquals(4, this.web.requests().size());
    }

    @ParameterizedTest @EnumSource
    void notTooOften(Runner runner) throws Exception
    {
        /* Two requests in all: the next ones are in an hour */
        var rate = RateLimiter.of("api", RateLimiterConfig.custom().limitForPeriod(2).limitRefreshPeriod(Duration.ofHours(1)).timeoutDuration(Duration.ZERO).build());
        var page = this.answers("/1", FakeWeb.page(503, "down"), FakeWeb.page(200, "a"));
        var pages = ResilienceSamples.notTooOften(this.client, List.of(page), rate, ResilienceSamples.patient());

        assertEquals("a", new String(runner.run(pages).get(pages).iterator().next()));
        assertThrows(RunException.class, () -> runner.run(pages));
        assertEquals(2, this.web.requests().size());
    }

    /* A stopped run doesn't wait for its turn */
    @ParameterizedTest @EnumSource
    void stoppedWhileItWaitsForItsTurn(Runner runner) throws Exception
    {
        var rate = RateLimiter.of("api", RateLimiterConfig.custom().limitForPeriod(1).limitRefreshPeriod(Duration.ofHours(1)).timeoutDuration(Duration.ofHours(2)).build());
        rate.acquirePermission();
        var pages = ResilienceSamples.notTooOften(this.client, List.of(this.web.uri("/1")), rate, ResilienceSamples.patient());

        var run = new FutureTask<>(() -> assertThrows(RunException.class, () -> runner.run(pages)));
        var thread = Thread.startVirtualThread(run);
        while (rate.getMetrics().getNumberOfWaitingThreads() == 0)
            Thread.sleep(1);
        thread.interrupt();
        run.get();
        assertEquals(List.of(), this.web.requests());
    }

    @ParameterizedTest @EnumSource
    void untilReady(Runner runner) throws Exception
    {
        var export = this.answers("/export", FakeWeb.page(200, "{\"status\": \"pending\"}"), FakeWeb.page(200, "{\"status\": \"ready\"}"));
        var ready = ResilienceSamples.untilReady(this.client, export);
        assertEquals(new ResilienceSamples.Export("ready"), runner.run(ready).get(ready));
    }

    @ParameterizedTest @EnumSource
    void through(Runner runner) throws Exception
    {
        var retry = ResilienceSamples.through(Failsafe.with(RetryPolicy.builder().withMaxRetries(1).build()));
        var page = this.answers("/1", FakeWeb.page(503, "down"), FakeWeb.page(200, "a"));
        var read = Flow.from(() -> page).pipe(FlowHttp.getBytes(this.client)).with(retry).collect();
        assertEquals("a", new String(runner.run(read).get(read)));

        var error = assertThrows(RunException.class, () -> runner.run(Flow.from(() -> this.web.uri("/missing")).pipe(FlowHttp.getBytes(this.client)).with(retry)));
        assertInstanceOf(FlowHttp.HttpStatusException.class, error.getCause());
    }

    /* Failsafe ends by itself */
    @ParameterizedTest @EnumSource
    void throughWhenStopped(Runner runner) throws Exception
    {
        var started = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var retry = ResilienceSamples.through(Failsafe.with(RetryPolicy.builder().withMaxRetries(5).build()));
        var step = Flow.from(() -> {
            if (calls.incrementAndGet() == 1)
            {
                started.countDown();
                new CountDownLatch(1).await();
            }
            return "again";
        }).with(retry).nonFatal();

        var run = new FutureTask<>(() -> assertThrows(RunException.class, () -> runner.run(step)));
        var thread = Thread.startVirtualThread(run);
        started.await();
        thread.interrupt();
        run.get();
        assertEquals(1, calls.get());
    }

    /* The time starts with the stall: a machine that is slow to ask, or to answer, doesn't reach the limit */
    private static TimeLimiter onceItStalls(Semaphore stalls)
    {
        return new TimeLimiterImpl("limit", TimeLimiterConfig.custom().timeoutDuration(Duration.ofMillis(200)).build()) {
            @Override
            public <T, F extends Future<T>> Callable<T> decorateFutureSupplier(Supplier<F> attempts)
            {
                return super.decorateFutureSupplier(() -> {
                    var attempt = attempts.get();
                    while (!attempt.isDone() && !stalls.tryAcquire())
                        LockSupport.parkNanos(1_000_000);
                    return attempt;
                });
            }
        };
    }

    /* The last one is for all the requests that follow */
    private URI answers(String path, HttpHandler... pages)
    {
        var asked = new AtomicInteger();
        return this.web.put(path, exchange -> pages[Math.min(asked.getAndIncrement(), pages.length - 1)].handle(exchange));
    }

    private void await() throws IOException
    {
        try {
            this.over.await();
        }
        catch (InterruptedException e) {
            throw new IOException(e);
        }
    }
}
