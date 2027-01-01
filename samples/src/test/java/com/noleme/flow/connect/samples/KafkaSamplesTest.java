package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.node.Node;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.io.EncoderFactory;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static com.noleme.flow.connect.samples.Orders.C;
import static com.noleme.flow.connect.samples.Orders.connect;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KafkaSamplesTest
{
    private final Broker broker = new Broker().topic("orders", 2).topic("payments", 1).topic("prices", 1).topic("measures", 1);
    private final MockProducer<byte[], byte[]> producer = new MockProducer<>(true, null, new ByteArraySerializer(), new ByteArraySerializer());
    @TempDir
    private Path dir;

    /* The settings are looked at before anything connects */
    @Test
    void readers()
    {
        assertNotNull(KafkaSamples.connect());
        assertNotNull(KafkaSamples.share());
    }

    @ParameterizedTest @EnumSource
    void topicToTopic(Runner runner) throws Exception
    {
        this.send(0, A);
        this.send(1, B);
        this.send(0, C);
        this.runUntil(runner, () -> this.broker.isDone("orders"), KafkaSamples.topicToTopic(connect(this.broker), this.producer));
        assertEquals(List.of("1", "3"), this.sent().stream().sorted().toList());
        assertEquals(0, this.broker.openConnections());
    }

    @Test
    void service() throws Exception
    {
        for (var order : List.of(A, C))
        {
            this.send(0, order);
            try (var _ = KafkaSamples.service(connect(this.broker), this.producer)) {
                while (!this.sent().contains(order.id()))
                    Thread.sleep(5);
            }
            assertTrue(this.broker.isDone("orders"));
            assertEquals(0, this.broker.openConnections());
        }
        assertEquals(List.of("1", "3"), this.sent());
    }

    @ParameterizedTest @EnumSource
    void everyNight(Runner runner) throws Exception
    {
        this.send(0, A);
        this.send(1, B);
        var file = KafkaSamples.everyNight(connect(this.broker), this.dir.resolve("orders.jsonl"));
        assertEquals(2, Files.readAllLines(runner.run(file).get(file)).size());
        this.send(0, C);
        assertEquals(List.of(json(C)), Files.readAllLines(runner.run(file).get(file)));
        assertTrue(this.broker.isDone("orders"));
    }

    @ParameterizedTest @EnumSource
    void refusedRecords(Runner runner) throws Exception
    {
        this.send(0, A);
        this.broker.send("orders", 0, Instant.EPOCH, "{oops");
        this.send(0, C);
        var saved = new CopyOnWriteArrayList<Order>();
        this.runUntil(runner, () -> this.broker.isDone("orders"), KafkaSamples.refusedRecords(connect(this.broker), this.producer, saved::add));
        assertEquals(2, saved.size());
        assertEquals(List.of("{oops"), this.sent());
        assertNotNull(this.producer.history().getFirst().headers().lastHeader("refused-because"));
    }

    @ParameterizedTest @EnumSource
    void fileToTopic(Runner runner) throws Exception
    {
        runner.run(KafkaSamples.fileToTopic(Files.write(this.dir.resolve("orders"), Orders.lines(A, B, C)), this.producer));
        assertEquals(List.of(json(A), json(B), json(C)), this.sent());
    }

    @ParameterizedTest @EnumSource
    void totalsPerMinute(Runner runner) throws Exception
    {
        this.send(0, A);
        this.send(1, B);
        this.send(0, C);
        this.runUntil(runner, () -> this.producer.history().size() == 2, KafkaSamples.totalsPerMinute(connect(this.broker), this.producer));
        assertEquals("ada@2026-12-23T08:10:00Z", new String(this.producer.history().getFirst().key()));
        assertEquals(List.of("1500", "200"), this.sent());
    }

    @ParameterizedTest @EnumSource
    void paidOrders(Runner runner) throws Exception
    {
        this.send(0, A);
        this.send(1, B);
        this.send(0, C);
        this.broker.send("payments", 0, A.at().plusSeconds(60), json(new KafkaSamples.Payment("1", 1_500)));
        this.broker.send("payments", 0, B.at().plusSeconds(900), json(new KafkaSamples.Payment("2", 200)));
        this.broker.send("payments", 0, C.at().plusSeconds(1), json(new KafkaSamples.Payment("3", 10)));
        this.runUntil(runner, () -> !this.producer.history().isEmpty(), KafkaSamples.paidOrders(connect(this.broker), this.producer));
        assertEquals(List.of("1"), this.sent());
    }

    @ParameterizedTest @EnumSource
    void discounted(Runner runner) throws Exception
    {
        this.send(0, A);
        this.send(1, B);
        this.send(0, C);
        this.broker.send("prices", 0, A.at().minusSeconds(60), json(new KafkaSamples.Price("ada", 0.5)));
        this.broker.send("prices", 0, C.at().plusSeconds(60), json(new KafkaSamples.Price("ada", 0.1)));
        this.runUntil(runner, () -> this.producer.history().size() == 3, KafkaSamples.discounted(connect(this.broker), this.producer));
        assertEquals(List.of("1000.0", "200.0", "750.0"), this.sent().stream().sorted().toList());
    }

    @ParameterizedTest @EnumSource
    void avro(Runner runner) throws Exception
    {
        var schema = SchemaBuilder.record("Measure").fields().requiredString("name").requiredLong("value").endRecord();
        var record = new GenericData.Record(schema);
        record.put("name", "a");
        record.put("value", 12L);
        var out = new ByteArrayOutputStream();
        var encoder = EncoderFactory.get().binaryEncoder(out, null);
        new GenericDatumWriter<GenericRecord>(schema).write(record, encoder);
        encoder.flush();
        this.broker.send("measures", 0, out.toString(StandardCharsets.UTF_8));
        var saved = new CopyOnWriteArrayList<GenericRecord>();
        this.runUntil(runner, () -> !saved.isEmpty(), KafkaSamples.avro(connect(this.broker), schema, saved::add));
        assertEquals(record, saved.getFirst());
    }

    private void send(int partition, Order order) throws Exception
    {
        this.broker.send("orders", partition, order.at(), json(order));
    }

    private static String json(Object value) throws Exception
    {
        return new String(FlowJson.write().transform(value));
    }

    private List<String> sent()
    {
        return this.producer.history().stream().map(record -> new String(record.value())).toList();
    }

    /* These flows never end: they are interrupted, as an application that is told to stop does */
    private void runUntil(Runner runner, BooleanSupplier done, Node... nodes) throws Exception
    {
        var failure = new CopyOnWriteArrayList<Exception>();
        var run = Thread.ofVirtual().start(() -> {
            try {
                runner.run(nodes);
            }
            catch (Exception e) {
                failure.add(e);
            }
        });
        while (!done.getAsBoolean() && run.isAlive())
            Thread.sleep(5);
        if (!done.getAsBoolean())
            throw failure.getFirst();
        run.interrupt();
        run.join();
    }
}
