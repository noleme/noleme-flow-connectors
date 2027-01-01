package com.noleme.flow.connect.samples;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.FlowText;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.connect.commons.generator.BatchGenerator;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaProperties;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.Slice;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericDatumReader;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.io.DecoderFactory;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;

final class KafkaSamples
{
    private KafkaSamples() {}

    static byte[] bytes(String text)
    {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * The reader that the other samples open.
     */
    static Extractor<KafkaReader> connect()
    {
        return FlowKafka.connect(Map.of(
            "bootstrap.servers", "localhost:9092",
            "group.id", "totals"
        ), KafkaProperties.of(Duration.ofSeconds(15))); // how long the others wait for a partition that has nothing: ZERO without joins nor windows
    }

    /**
     * The same, for several instances of a flow that share the work.
     */
    static Extractor<KafkaReader> share()
    {
        return FlowKafka.share(Map.of(
            "bootstrap.servers", "localhost:9092",
            "group.id", "totals"
        ), KafkaProperties.of(Duration.ofSeconds(15)), "orders", "payments"); // the topics that they share
    }

    /**
     * Filters a topic into another, endlessly, 64 customers at a time, each in order.
     */
    static Node topicToTopic(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
    {
        return Flow.open(kafka).stream(FlowKafka.read("orders")).setMaxParallelism(64, FlowKafka.key()) // in order for a customer
            .pipe(ConsumerRecord::value)
            .pipe(FlowJson.parseBytes(Order.class))
            .interruptIf(order -> order.amount() < 1_000)
            .pipe(order -> new ProducerRecord<>("large-orders", bytes(order.customer()), bytes(order.id())))
            .sink(FlowKafka.send(producer)) // an order is committed once this is done
        ;
    }

    /**
     * The same flow in a service, which completes what it took when it stops.
     */
    static AutoCloseable service(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
    {
        var run = Flow.createParallel(Concurrency.of(16), topicToTopic(kafka, producer)).start();
        return () -> run.end(Duration.ofSeconds(20)); // what isn't done by then is interrupted, and read again at the next start
    }

    /**
     * Each night, writes what arrived since the last run to a file.
     */
    static Recipient<Path> everyNight(Extractor<KafkaReader> kafka, Path target)
    {
        var file = Flow.open(() -> new PendingFile(target));

        /* It stops once there is nothing more to read, and the next run goes on from there */
        var written = Flow.open(kafka).stream(FlowKafka.readAvailable("orders"))
            .pipe(ConsumerRecord::value)
            .join(file, (order, out) -> out.appendLine(order))
            .accumulate(Collection::size)
        ;
        return file.waitFor(written).pipe(PendingFile::commit).collect();
    }

    /**
     * Sends the records that can't be read to another topic, and saves the others.
     */
    static Node refusedRecords(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer, Loader<Order> save)
    {
        var parse = FlowJson.parseBytes(Order.class);

        return Flow.open(kafka).stream(FlowKafka.read("orders")).setMaxParallelism(64)
            /* A record that can't be read goes to another topic, and the stream goes on */
            .pipe(record -> parse.transform(record.value())).nonFatal(FlowKafka.refuse(producer, "orders-refused"))
            .sink(save) // a failure here isn't about the record: it stops the run, and nothing is lost
        ;
    }

    /**
     * Loads a file into a topic, a thousand records at a time.
     */
    static Node fileToTopic(Path orders, Producer<byte[], byte[]> producer)
    {
        var lines = FlowText.lines();

        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(in -> BatchGenerator.of(lines.transform(in), 1_000))
            .pipe(batch -> batch.stream().map(line -> new ProducerRecord<byte[], byte[]>("orders", bytes(line))).toList())
            .sink(FlowKafka.sendAll(producer))
        ;
    }

    record Total(Instant minute, String customer, long amount) {}

    /**
     * Totals per customer and per minute, sent to a topic.
     */
    static Node totalsPerMinute(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
    {
        return Flow.open(kafka).stream(FlowKafka.withClock(FlowKafka.read("orders"))) // a minute ends even if no order comes after it
            .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofSeconds(10)).idleAfter(Duration.ofMinutes(1)))
            .interruptIf(FlowKafka.isTime())
            .pipe(ConsumerRecord::value)
            .pipe(FlowJson.parseBytes(Order.class))
            .accumulate(Window.tumbling(Duration.ofMinutes(1)), (minute, orders) -> CommonsSamples.totals(orders).entrySet().stream()
                .map(total -> new Total(minute, total.getKey(), total.getValue()))
                .map(total -> new ProducerRecord<>("totals", bytes(total.customer() + "@" + minute), bytes("" + total.amount())))
                .toList()
            )
            .sink(FlowKafka.sendAll(producer)) // the minute's orders are committed once this is done
        ;
    }

    record Payment(String order, long amount) {}
    record Paid(Order order, Payment payment) {}

    /**
     * A topic whose records hold JSON, by the time that they tell.
     */
    static <T> Slice<FlowOut<KafkaReader>, FlowOut<T>> topic(String name, Class<T> type)
    {
        return Slice.of(name, kafka -> kafka.stream(FlowKafka.read(name)).setMaxParallelism(16)
            .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofSeconds(10)).idleAfter(Duration.ofMinutes(1)))
            .pipe(ConsumerRecord::value)
            .pipe(FlowJson.parseBytes(type))
        );
    }

    /**
     * Joins each order with its payment, if it comes within ten minutes.
     */
    static Node paidOrders(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
    {
        var reader = Flow.open(kafka); // one consumer for both topics, and one commit
        var orders = reader.pipe(topic("orders", Order.class));
        var payments = reader.pipe(topic("payments", Payment.class));

        return orders
            .join(Window.after(Duration.ofMinutes(10), payments).on(Order::id, Payment::order), Paid::new)
            .interruptIf(paid -> paid.payment().amount() < paid.order().amount())
            .pipe(paid -> new ProducerRecord<>("paid-orders", bytes(paid.order().customer()), bytes(paid.order().id())))
            .sink(FlowKafka.send(producer))
        ;
    }

    record Price(String customer, double discount) {}

    /**
     * Applies to each order the discount that its customer had at that time.
     */
    static Node discounted(Extractor<KafkaReader> kafka, Producer<byte[], byte[]> producer)
    {
        var reader = Flow.open(kafka);
        var orders = reader.pipe(topic("orders", Order.class));
        var prices = reader.pipe(topic("prices", Price.class));

        return orders
            /* The customer's last price at the time of the order, if there is one */
            .join(Window.before(Duration.ofDays(1), prices).latest().on(Order::customer, Price::customer), (order, price) ->
                order.amount() * (1 - price.map(Price::discount).orElse(0.0))
            )
            .pipe(amount -> new ProducerRecord<byte[], byte[]>("discounted", bytes("" + amount)))
            .sink(FlowKafka.send(producer))
        ;
    }

    /**
     * Reads Avro records.
     */
    static Node avro(Extractor<KafkaReader> kafka, Schema schema, Loader<GenericRecord> save)
    {
        return Flow.open(kafka).stream(FlowKafka.read("measures")).setMaxParallelism(16)
            .pipe(ConsumerRecord::value)
            /* Avro itself: a reader isn't thread-safe, so each item has its own */
            .pipe(value -> new GenericDatumReader<GenericRecord>(schema).read(null, DecoderFactory.get().binaryDecoder(value, null)))
            .sink(save)
        ;
    }
}
