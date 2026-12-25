package com.noleme.flow.connect.micrometer;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.ParallelOptions;
import com.noleme.flow.PipelineOptions;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.FlowRuntime;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.listener.FlowEvent;
import com.noleme.flow.listener.FlowListener;
import com.noleme.flow.listener.FlowRun;
import com.noleme.flow.listener.FlowStep;
import com.noleme.flow.listener.StepState;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.Slice;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowMetricsTest
{
    private final MockClock clock = new MockClock();
    private final MeterRegistry registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, this.clock);

    @ParameterizedTest @EnumSource
    void aRun(Watched runtime) throws Exception
    {
        var total = Flow.stream(() -> items(range(10))).name("orders")
            .pipe(FlowMetricsTest::price).name("price").nonFatal()
            .interruptIf(price -> price == 9).name("nines")
            .accumulate(Collection::size).name("total")
            .collect()
        ;
        assertEquals(7, runtime.create(this.metrics(), total).run().get(total));

        var expected = new HashMap<>(Map.ofEntries(
            Map.entry("run error=none", 1.0),
            Map.entry("generator error=none outcome=completed step=orders", 10.0),
            Map.entry("generator error=none outcome=ended step=orders", 1.0),
            Map.entry("step error=none outcome=completed step=price", 8.0),
            Map.entry("step error=TimeoutException outcome=interrupted step=price", 2.0),
            Map.entry("step error=none outcome=completed step=nines", 7.0),
            Map.entry("step error=none outcome=interrupted step=nines", 1.0),
            Map.entry("step error=none outcome=completed step=total", 1.0),
            Map.entry("items state=running step=orders", 0.0),
            Map.entry("items state=waiting step=orders", 0.0),
            Map.entry("values step=orders", 0.0),
            Map.entry("values step=price", 0.0),
            Map.entry("values step=nines", 0.0),
            Map.entry("values step=total", 0.0)
        ));
        /* Each time an actor ran. Nothing waits in a pipeline */
        if (runtime == Watched.PARALLEL)
            expected.put("wait", 30.0);
        assertEquals(expected, this.series());
        assertTrue(this.registry.getMeters().stream().allMatch(meter -> "test".equals(meter.getId().getTag("flow"))));
    }

    /* The times are those that the runtime tells, whoever measures them */
    @ParameterizedTest @EnumSource
    void times(Watched runtime) throws Exception
    {
        var events = new ConcurrentLinkedQueue<FlowEvent>();
        var metrics = this.metrics();
        var slow = Flow.stream(() -> items(range(3))).name("orders").pipe(i -> {
            Thread.sleep(5);
            return i;
        }).name("price");
        runtime.create(event -> {
            events.add(event);
            metrics.on(event);
        }, slow).run();

        var ran = events.stream().filter(FlowEvent.StepRan.class::isInstance).map(FlowEvent.StepRan.class::cast).toList();
        assertEquals(sum(ran.stream().filter(step -> step.step().name().orElseThrow().equals("price")).map(FlowEvent.StepRan::took)), this.nanos("noleme.flow.step"));
        assertEquals(sum(ran.stream().filter(step -> step.step().name().orElseThrow().equals("orders")).map(FlowEvent.StepRan::took)), this.nanos("noleme.flow.generator"));
        assertEquals(sum(ran.stream().flatMap(step -> step.waited().stream())), this.nanos("noleme.flow.wait"));
        assertEquals(sum(events.stream().flatMap(event -> event instanceof FlowEvent.RunEnded(_, var took, _) ? Stream.of(took) : Stream.empty())), this.nanos("noleme.flow.run"));
        assertTrue(this.nanos("noleme.flow.step") >= Duration.ofMillis(15).toNanos());
    }

    @ParameterizedTest @EnumSource
    void aStepThatFails(Watched runtime)
    {
        var refused = Flow.from(() -> 1).name("one").pipe(_ -> { throw new IOException("refused"); }).name("save");
        assertThrows(RunException.class, () -> runtime.create(this.metrics(), refused).run());

        assertEquals(1, this.series().get("step error=none outcome=completed step=one"));
        assertEquals(1, this.series().get("step error=IOException outcome=failed step=save"));
        assertEquals(1, this.series().get("run error=IOException"));
        assertNull(this.series().get("run error=none"));
        /* What the run held when it failed isn't held any more */
        assertEquals(0, this.series().get("values step=one"));
    }

    @ParameterizedTest @EnumSource
    void errorsOfEachKind(Watched runtime)
    {
        this.fail(runtime, Flow.from(() -> { throw new StackOverflowError(); }).name("deep"));
        assertEquals(1, this.series().get("step error=StackOverflowError outcome=failed step=deep"));
        assertEquals(1, this.series().get("run error=StackOverflowError"));

        this.fail(runtime, Flow.from(() -> { throw new IllegalStateException() {}; }).name("anonymous"));
        assertEquals(1, this.series().get("step error=IllegalStateException outcome=failed step=anonymous"));

        this.fail(runtime, Flow.stream(() -> () -> { throw new IOException("cut"); }).name("source"));
        assertEquals(1, this.series().get("generator error=IOException outcome=failed step=source"));
    }

    /* Closing a resource, an item's callback and the caller's interrupt aren't a step's */
    @ParameterizedTest @EnumSource
    void errorsThatNoStepHas(Watched runtime)
    {
        this.fail(runtime, Flow.open(() -> (AutoCloseable) () -> { throw new IOException("closing"); }).name("opened"));
        assertEquals(1, this.series().get("run error=IOException"));

        this.fail(runtime, Flow.stream(() -> () -> Next.item(1).onDone(() -> { throw new UnsupportedOperationException(); })).name("acknowledged"));
        assertEquals(1, this.series().get("run error=UnsupportedOperationException"));

        var never = new CountDownLatch(1);
        this.fail(runtime, Flow.from(() -> {
            never.await();
            return 1;
        }).pipe(i -> i).name("after"), Thread.currentThread()::interrupt);
        assertEquals(1, this.series().get("run error=InterruptedException"));

        assertTrue(this.series().keySet().stream().noneMatch(series -> series.contains("outcome=failed")), this.series()::toString);
    }

    /* Those of a slice have its path, and what has no name isn't there, except in what adds up every step */
    @ParameterizedTest @EnumSource
    void names(Watched runtime) throws Exception
    {
        Slice<FlowOut<Integer>, FlowOut<Integer>> quote = Slice.of("quote", item -> item.pipe(new Doubled()).pipe(i -> i).pipe(i -> i).name("rounded"));
        var one = Flow.from(() -> 1);
        runtime.create(this.metrics(), quote.apply(quote.apply(one)), Flow.stream(() -> items(range(2))).pipe(i -> i)).run();

        assertEquals(
            List.of("quote#1/Doubled", "quote#1/rounded", "quote#2/Doubled", "quote#2/rounded"),
            this.registry.getMeters().stream().map(meter -> meter.getId().getTag("step")).filter(step -> step != null).distinct().sorted().toList()
        );
        assertNull(this.registry.find("noleme.flow.generator").meter());
        assertNull(this.registry.find("noleme.flow.items").meter());
        if (runtime == Watched.PARALLEL)
            assertEquals(7 + 3 + 2, this.series().get("wait"));
    }

    /* Two lines for one name: the timers add up, and so do the gauges, of which a registry only keeps the first */
    @ParameterizedTest @EnumSource
    void aNameForSeveralSteps(Watched runtime) throws Exception
    {
        var held = new AtomicReference<Double>();
        var first = Flow.from(() -> 1).name("part");
        var second = Flow.from(() -> 2).name("part");
        var look = first.join(second, (_, _) -> {
            held.set(this.series().get("values step=part"));
            return 0;
        });
        /* A value is kept until the last step that takes it starts */
        runtime.create(this.metrics(), look.join(first, Integer::sum).join(second, Integer::sum)).run();

        assertEquals(2, held.get());
        assertEquals(2, this.series().get("step error=none outcome=completed step=part"));
        assertEquals(0, this.series().get("values step=part"));
    }

    /* A name for a stream and for a step: each kind has its own metrics, and they share the others */
    @ParameterizedTest @EnumSource
    void aNameForStepsOfTwoKinds(Watched runtime) throws Exception
    {
        var held = new AtomicReference<Map<String, Double>>();
        var step = Flow.from(() -> 1).name("same");
        var stream = Flow.stream(() -> items(range(1))).name("same");
        var look = stream.join(step, (_, _) -> {
            held.set(this.series());
            return 0;
        });
        /* A value is kept until the last step that takes it starts */
        runtime.create(this.metrics(), look.join(stream, Integer::sum).join(step, Integer::sum)).run();

        assertEquals(2, held.get().get("values step=same"));
        assertEquals(1, held.get().get("items state=running step=same"));
        assertEquals(1, this.series().get("generator error=none outcome=completed step=same"));
        assertEquals(1, this.series().get("step error=none outcome=completed step=same"));
    }

    /* Each run has a FlowMetrics of its own, which is gone by the second round: the gauges go on */
    @ParameterizedTest @EnumSource
    void runsAtOnce(Watched runtime) throws Exception
    {
        for (int round = 1; round <= 2; round++)
        {
            var there = new CountDownLatch(2);
            var hold = new CountDownLatch(1);
            Callable<Object> run = () -> {
                var orders = Flow.stream(() -> items(range(3))).name("orders");
                var priced = orders.pipe(i -> {
                    there.countDown();
                    hold.await();
                    return i;
                }).name("price");
                return runtime.create(this.metrics(), priced.join(orders, Integer::sum)).run();
            };

            try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
                var runs = List.of(callers.submit(run), callers.submit(run));
                there.await();
                System.gc();
                var held = this.series();
                hold.countDown();
                assertEquals(2, held.get("items state=running step=orders"));
                assertEquals(2, held.get("values step=orders"));
                for (var each : runs)
                    each.get();
            }
            System.gc();
            assertEquals(0, this.series().get("items state=running step=orders"));
            assertEquals(0, this.series().get("values step=orders"));
            assertEquals(2 * round, this.series().get("run error=none"));
            assertEquals(6 * round, this.series().get("step error=none outcome=completed step=price"));
        }
    }

    @ParameterizedTest @EnumSource
    void nothingIsLostBetweenThreads(Watched runtime) throws Exception
    {
        var flow = runtime.create(this.metrics(), Flow.stream(() -> items(range(500))).setMaxParallelism(8).name("orders").pipe(i -> {
            if (i % 2 == 0)
                throw new IOException("refused");
            return i;
        }).name("price").nonFatal());

        try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
            var runs = new ArrayList<Future<?>>();
            for (int i = 0; i < 8; i++)
                runs.add(callers.submit(() -> flow.run()));
            for (var run : runs)
                run.get();
        }
        assertEquals(8 * 250, this.series().get("step error=none outcome=completed step=price"));
        assertEquals(8 * 250, this.series().get("step error=IOException outcome=interrupted step=price"));
        assertEquals(8 * 500, this.series().get("generator error=none outcome=completed step=orders"));
        assertEquals(0, this.series().get("items state=running step=orders"));
    }

    /* The same line creates their steps, so only the flow tells them apart */
    @ParameterizedTest @EnumSource
    void flowsAreApart(Watched runtime) throws Exception
    {
        this.oneInAnother(runtime, this.metrics(), one(), FlowMetrics.of(this.registry, "other"), one(), () -> {
            for (var flow : List.of("test", "other"))
                assertEquals(1, this.registry.get("noleme.flow.values").tags("flow", flow, "step", "one").gauge().value());
        });
        for (var flow : List.of("test", "other"))
            assertEquals(1, this.registry.get("noleme.flow.run").tags("flow", flow).timer().count());
    }

    /* As two versions of a flow in one application: neither run has the step of the other */
    @ParameterizedTest @EnumSource
    void runtimesOfOneFlow(Watched runtime) throws Exception
    {
        var before = Flow.from(() -> 1).name("one");
        var after = Flow.from(() -> 1).name("one");
        this.oneInAnother(runtime, this.metrics(), before, this.metrics(), after, () -> assertEquals(2, this.series().get("values step=one")));
        assertEquals(2, this.series().get("run error=none"));
        assertEquals(2, this.series().get("step error=none outcome=completed step=one"));
    }

    /* The orders of 0 s and 9 s have no payment, the payment of 8 s has no order, and the one of 1 s comes after it */
    @ParameterizedTest @EnumSource
    void itemsMissed(Watched runtime) throws Exception
    {
        var orders = seconds("orders", 0, 2, 4, 9);
        var payments = seconds("payments", 2, 4, 8, 1);
        runtime.create(this.metrics(), orders.join(Window.after(Duration.ofSeconds(1), payments).on(at -> at, at -> at), (order, _) -> order).name("paid")).run();

        assertEquals(Map.of(
            "items.missed reason=late step=payments", 1.0,
            "items.missed reason=unmatched step=paid/key", 2.0,
            "items.missed reason=unmatched step=paid/other key", 1.0
        ), this.series("items.missed"));
    }

    /* The payments stop, as when a process is told to: the orders that wait for them aren't done */
    @ParameterizedTest @EnumSource
    void itemsDropped(Watched runtime) throws Exception
    {
        var orders = seconds("orders", 1, 2, 3);
        var payments = Flow.stream(() -> Next::<Instant>stop).name("payments").timed(at -> at, Watermarks.bounded(Duration.ZERO));
        runtime.create(this.metrics(), orders.join(Window.after(Duration.ofSeconds(10), payments).on(at -> at, at -> at), (order, _) -> order).name("paid")).run();

        assertEquals(Map.of("items.missed reason=dropped step=paid/key", 3.0), this.series("items.missed"));
    }

    /* An order waits until the payments are past its time. They only come once one does: on their own, they could be ahead of the orders */
    @ParameterizedTest @EnumSource @Timeout(20)
    void itemsThatWait(Watched runtime) throws Exception
    {
        var waiting = new ConcurrentLinkedQueue<Double>();
        var metrics = this.metrics();
        var payments = Flow.stream(() -> {
            var seconds = items(List.of(1, 2, 3));
            return () -> waiting.stream().anyMatch(items -> items > 0) ? seconds.next() : Next.skip();
        }).name("payments").pipe(Instant::ofEpochSecond).timed(at -> at, Watermarks.bounded(Duration.ZERO));
        var last = seconds("orders", 1, 2, 3).join(Window.before(Duration.ofSeconds(1), payments).latest().on(_ -> 1, _ -> 1), (order, _) -> order);
        runtime.create(event -> {
            metrics.on(event);
            waiting.add(this.series().get("items state=waiting step=orders"));
        }, last).run();

        assertTrue(waiting.stream().anyMatch(items -> items > 0), waiting::toString);
        assertEquals(0, this.series().get("items state=waiting step=orders"));
    }

    /* It has none before the first item, nor once the stream is over */
    @ParameterizedTest @EnumSource
    void lag(Watched runtime) throws Exception
    {
        this.clock.add(Duration.ofSeconds(100).minusMillis(this.clock.wallTime()));
        var metrics = this.metrics();
        var seen = new ConcurrentLinkedQueue<Double>();
        FlowListener listener = event -> {
            metrics.on(event);
            seen.add(this.series().get("lag step=orders"));
        };
        var orders = seconds("orders", 7, 9);
        runtime.create(listener, orders.join(Window.after(Duration.ofSeconds(1), seconds("payments", 7, 9)).on(at -> at, at -> at), (order, _) -> order)).run();

        assertEquals(Double.NaN, seen.peek());
        assertTrue(seen.contains(93.0), seen::toString);
        assertEquals(Map.of("lag step=orders", Double.NaN, "lag step=payments", Double.NaN), this.series("lag"));
    }

    /* Two lines for one name, and two runs: the stream that is the furthest behind counts */
    @Test
    void lagOfStreamsWithTheSameName()
    {
        this.clock.add(Duration.ofSeconds(100).minusMillis(this.clock.wallTime()));
        var cards = new FlowStep(Optional.of("payments"), "payments(Payments.java:1)", FlowStep.Kind.GENERATOR, true);
        var transfers = new FlowStep(Optional.of("payments"), "payments(Payments.java:2)", FlowStep.Kind.GENERATOR, true);
        var metrics = this.metrics();

        metrics.on(new FlowEvent.RunStarted(new Reached(Map.of(cards, 8, transfers, 6))));
        assertEquals(Map.of("lag step=payments", 94.0), this.series("lag"));

        metrics.on(new FlowEvent.RunStarted(new Reached(Map.of(cards, 5, transfers, 9))));
        assertEquals(Map.of("lag step=payments", 95.0), this.series("lag"));
    }

    @ParameterizedTest @EnumSource
    void aRunThatEndedIsCollected(Watched runtime) throws Exception
    {
        for (var node : List.of(Flow.from(() -> 1).name("one"), Flow.from(() -> 1 / Integer.parseInt("0")).name("one")))
        {
            var run = new AtomicReference<WeakReference<FlowRun>>();
            var metrics = this.metrics();
            var flow = runtime.create(event -> {
                metrics.on(event);
                run.set(new WeakReference<>(event.run()));
            }, node);
            try {
                flow.run();
            }
            catch (RunException _) {
            }
            assertCollected(run.get());
            /* It isn't gone for want of these */
            Reference.reachabilityFence(flow);
            Reference.reachabilityFence(metrics);
        }
    }

    @Test
    void aRegistryIsCollected() throws Exception
    {
        var registry = new SimpleMeterRegistry();
        Watched.PIPELINE.create(FlowMetrics.of(registry, "test"), seconds("orders", 1)).run();
        var gone = new WeakReference<>(registry);
        registry = null;
        assertCollected(gone);
    }

    @Test
    void whatIsRequired()
    {
        assertThrows(NullPointerException.class, () -> FlowMetrics.of(null, "test"));
        assertThrows(NullPointerException.class, () -> FlowMetrics.of(this.registry, null));
    }

    private FlowMetrics metrics()
    {
        return FlowMetrics.of(this.registry, "test");
    }

    private void fail(Watched runtime, Node node)
    {
        this.fail(runtime, node, () -> {});
    }

    private void fail(Watched runtime, Node node, Runnable before)
    {
        var flow = runtime.create(this.metrics(), node);
        before.run();
        assertThrows(Throwable.class, flow::run);
        Thread.interrupted();
    }

    /**
     * Runs a flow in a step of another one, and looks at the metrics while both hold the value of their first step.
     */
    private void oneInAnother(Watched runtime, FlowListener outer, FlowOut<Integer> ofOuter, FlowListener inner, FlowOut<Integer> ofInner, Runnable look) throws Exception
    {
        var looker = ofInner.pipe(i -> {
            look.run();
            return i;
        });
        var holder = ofOuter.pipe(i -> {
            runtime.create(inner, looker.join(ofInner, Integer::sum)).run();
            return i;
        });
        runtime.create(outer, holder.join(ofOuter, Integer::sum)).run();
    }

    /**
     * @return the count of each timer and counter, and the value of each gauge, as "step error=none outcome=completed step=price"
     */
    private Map<String, Double> series()
    {
        return this.registry.getMeters().stream().collect(Collectors.toMap(meter -> name(meter.getId()), meter -> switch (meter) {
            case Timer timer -> (double) timer.count();
            case Counter counter -> counter.count();
            case Gauge gauge -> gauge.value();
            default -> throw new IllegalStateException("unexpected " + meter.getId());
        }));
    }

    private Map<String, Double> series(String prefix)
    {
        return this.series().entrySet().stream()
            .filter(series -> series.getKey().startsWith(prefix + " "))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
        ;
    }

    private static String name(Meter.Id id)
    {
        return id.getName().replace("noleme.flow.", "") + id.getTags().stream()
            .filter(tag -> !tag.getKey().equals("flow"))
            .map(tag -> " " + tag.getKey() + "=" + tag.getValue())
            .collect(Collectors.joining())
        ;
    }

    private long nanos(String metric)
    {
        return Math.round(this.registry.find(metric).timers().stream().mapToDouble(timer -> timer.totalTime(TimeUnit.NANOSECONDS)).sum());
    }

    private static long sum(Stream<Duration> durations)
    {
        return durations.mapToLong(Duration::toNanos).sum();
    }

    private static void assertCollected(WeakReference<?> reference) throws InterruptedException
    {
        for (int i = 0; i < 100 && reference.get() != null; i++)
        {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(reference.get());
    }

    private static FlowOut<Integer> one()
    {
        return Flow.from(() -> 1).name("one");
    }

    private static int price(int order) throws TimeoutException
    {
        if (order < 2)
            throw new TimeoutException("too slow");
        return order;
    }

    private static List<Integer> range(int size)
    {
        return IntStream.range(0, size).boxed().toList();
    }

    private static <T> Generator<T> items(List<T> items)
    {
        var left = items.iterator();
        return () -> left.hasNext() ? Next.item(left.next()) : Next.end();
    }

    private static FlowOut<Instant> seconds(String name, Integer... seconds)
    {
        return Flow.stream(() -> items(List.of(seconds))).name(name).pipe(Instant::ofEpochSecond).timed(at -> at, Watermarks.bounded(Duration.ZERO));
    }

    private record Doubled() implements Transformer<Integer, Integer>
    {
        @Override
        public Integer transform(Integer input)
        {
            return input * 2;
        }
    }

    /**
     * A run whose streams are at these seconds.
     */
    private record Reached(Map<FlowStep, Integer> seconds) implements FlowRun
    {
        @Override
        public UUID uid()
        {
            return new UUID(0, 0);
        }

        @Override
        public Set<FlowStep> steps()
        {
            return this.seconds.keySet();
        }

        @Override
        public StepState state(FlowStep step)
        {
            return new StepState(0, 0, 0, Optional.of(Instant.ofEpochSecond(this.seconds.get(step))));
        }
    }

    private enum Watched
    {
        PIPELINE,
        PARALLEL;

        FlowRuntime create(FlowListener listener, Node... nodes)
        {
            return switch (this) {
                case PIPELINE -> Flow.createPipeline(new PipelineOptions().withListener(listener), nodes);
                case PARALLEL -> Flow.createParallel(ParallelOptions.of(Concurrency.of(8)).withListener(listener), nodes);
            };
        }
    }
}
