package com.noleme.flow.connect.samples;

import com.noleme.flow.compiler.FlowRuntime;
import com.noleme.flow.connect.samples.KafkaSamples.Paid;
import com.noleme.flow.connect.samples.KafkaSamples.Payment;
import com.noleme.flow.connect.samples.MicrometerSamples.Invoice;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.node.Node;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.micrometer.core.instrument.distribution.pause.PauseDetector;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeoutException;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static com.noleme.flow.connect.samples.Orders.C;
import static com.noleme.flow.connect.samples.Orders.connect;
import static com.noleme.flow.connect.samples.Orders.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MicrometerSamplesTest
{
    private final MeterRegistry registry = new SimpleMeterRegistry();
    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void invoices(Measured runtime) throws Exception
    {
        var saved = new CopyOnWriteArrayList<Invoice>();
        var orders = Files.write(this.dir.resolve("orders"), Orders.lines(A, B, C));
        runtime.create(this.registry, MicrometerSamples.invoices(orders, order -> {
            if (order.equals(B))
                throw new TimeoutException("no price");
            return new Invoice(order, order.amount() * 2);
        }, saved::add)).run();

        assertEquals(2, saved.size());
        assertEquals(2, this.count("step", "step", "price", "outcome", "completed"));
        assertEquals(1, this.count("step", "step", "price", "outcome", "interrupted", "error", "TimeoutException"));
        assertEquals(2, this.count("step", "step", "save"));
        assertEquals(3, this.count("generator", "step", "orders", "outcome", "completed"));
        assertEquals(1, this.count("run", "error", "none"));
    }

    @ParameterizedTest @EnumSource
    void paidOrders(Measured runtime) throws Exception
    {
        var broker = new Broker().topic("orders", 1).topic("payments", 1);
        for (var order : List.of(A, B, C))
            broker.send("orders", 0, order.at(), new String(json(order)));
        broker.send("payments", 0, A.at().plusSeconds(60), new String(json(new Payment("1", 1_500))));
        /* Past the ten minutes that B waits */
        broker.send("payments", 0, C.at(), new String(json(new Payment("4", 10))));

        var saved = new CopyOnWriteArrayList<Paid>();
        var flow = runtime.create(this.registry, MicrometerSamples.paidOrders(connect(broker), saved::add));
        /* It never ends: it is interrupted, as an application that is told to stop does */
        var run = Thread.ofVirtual().start(() -> {
            try {
                flow.run();
            }
            catch (Exception _) {
            }
        });
        while (run.isAlive() && (this.missed("paid/key", "unmatched") == 0 || this.count("step", "step", "save") == 0))
            Thread.sleep(5);
        assertTrue(this.registry.get("noleme.flow.lag").tag("step", "orders").gauge().value() > 0);
        run.interrupt();
        run.join();

        assertEquals("1", saved.getFirst().order().id());
        assertEquals(1, this.missed("paid/key", "unmatched"));
        assertEquals(1, this.count("run", "error", "InterruptedException"));
    }

    @Test
    void histograms() throws Exception
    {
        var published = new ConcurrentHashMap<String, Boolean>();
        /* A registry that keeps numbers in memory has no use for a histogram, so this looks at what it's asked for */
        var asked = new SimpleMeterRegistry()
        {
            @Override
            protected Timer newTimer(Meter.Id id, DistributionStatisticConfig config, PauseDetector pauses)
            {
                published.put(id.getName(), config.isPercentileHistogram());
                return super.newTimer(id, config, pauses);
            }
        };
        MicrometerSamples.histograms(asked);
        var orders = Files.write(this.dir.resolve("orders"), Orders.lines(A));
        MicrometerSamples.pipeline(asked, MicrometerSamples.invoices(orders, order -> new Invoice(order, 1), _ -> {})).run();

        assertEquals(Map.of("noleme.flow.step", true, "noleme.flow.generator", false, "noleme.flow.run", false), published);
    }

    private long count(String metric, String... tags)
    {
        return this.registry.find("noleme.flow." + metric).tags(tags).timers().stream().mapToLong(Timer::count).sum();
    }

    private double missed(String step, String reason)
    {
        var counter = this.registry.find("noleme.flow.items.missed").tags("step", step, "reason", reason).counter();
        return counter == null ? 0 : counter.count();
    }

    private enum Measured
    {
        PIPELINE,
        PARALLEL;

        FlowRuntime create(MeterRegistry registry, Node flow)
        {
            return switch (this) {
                case PIPELINE -> MicrometerSamples.pipeline(registry, flow);
                case PARALLEL -> MicrometerSamples.parallel(registry, flow);
            };
        }
    }
}
