package com.noleme.flow.connect.samples;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.ParallelOptions;
import com.noleme.flow.PipelineOptions;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.FlowRuntime;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.micrometer.FlowMetrics;
import com.noleme.flow.connect.samples.KafkaSamples.Paid;
import com.noleme.flow.connect.samples.KafkaSamples.Payment;
import com.noleme.flow.node.Node;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

final class MicrometerSamples
{
    private MicrometerSamples() {}

    /**
     * Gives the metrics of a flow to a registry.
     */
    static FlowRuntime parallel(MeterRegistry registry, Node invoices)
    {
        var options = ParallelOptions.of(Concurrency.of(16)).withListener(FlowMetrics.of(registry, "invoices"));

        return Flow.createParallel(options, invoices);
    }

    /**
     * The same, for a pipeline.
     */
    static FlowRuntime pipeline(MeterRegistry registry, Node invoices)
    {
        var options = new PipelineOptions().withListener(FlowMetrics.of(registry, "invoices"));

        return Flow.createPipeline(options, invoices);
    }

    record Invoice(Order order, long price) {}

    /**
     * A flow whose steps are named after what they do.
     */
    static Node invoices(Path orders, Transformer<Order, Invoice> price, Loader<Invoice> save)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream) // it has no name, so no metrics of its own
            .stream(FlowJson.values(Order.class)).setMaxParallelism(8).name("orders")
            .pipe(price).name("price").nonFatal()
            .sink(save).name("save")
        ;
    }

    /**
     * Joins two topics by time, and names the steps that tell how far behind they are, and what they lose.
     */
    static Node paidOrders(Extractor<KafkaReader> kafka, Loader<Paid> save)
    {
        var lateness = Watermarks.bounded(Duration.ofSeconds(10)).idleAfter(Duration.ofMinutes(1));
        var reader = Flow.open(kafka);

        var payments = reader
            .stream(FlowKafka.read("payments")).setMaxParallelism(16).name("payments")
            .timed(FlowKafka.time(), lateness)
            .pipe(ConsumerRecord::value)
            .pipe(FlowJson.parseBytes(Payment.class)).name("parse-payment")
        ;
        return reader
            .stream(FlowKafka.read("orders")).setMaxParallelism(16).name("orders") // its lag, and the orders that come late
            .timed(FlowKafka.time(), lateness)
            .pipe(ConsumerRecord::value)
            .pipe(FlowJson.parseBytes(Order.class)).name("parse-order")
            .join(Window.after(Duration.ofMinutes(10), payments).on(Order::id, Payment::order), Paid::new).name("paid") // what is unmatched
            .sink(save).name("save")
        ;
    }

    /**
     * Has Micrometer publish what percentiles are computed from, for the time of steps.
     */
    static void histograms(MeterRegistry registry)
    {
        registry.config().meterFilter(new MeterFilter()
        {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config)
            {
                if (!id.getName().equals("noleme.flow.step"))
                    return config;
                return DistributionStatisticConfig.builder().percentilesHistogram(true).build().merge(config);
            }
        });
    }
}
