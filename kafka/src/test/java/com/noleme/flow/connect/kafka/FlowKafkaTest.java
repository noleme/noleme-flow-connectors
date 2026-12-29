package com.noleme.flow.connect.kafka;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.Runner;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FlowKafkaTest
{
    private final MockProducer<byte[], byte[]> producer = new MockProducer<>(true, null, new ByteArraySerializer(), new ByteArraySerializer());
    /* What the brokers answer is up to the test */
    private final MockProducer<byte[], byte[]> slow = new MockProducer<>(false, null, new ByteArraySerializer(), new ByteArraySerializer());

    @ParameterizedTest @EnumSource
    void sends(Runner runner) throws Exception
    {
        runner.run(Flow.stream(() -> new IterableGenerator<>(IntStream.range(0, 100).boxed().toList())).setMaxParallelism(8)
            .pipe(i -> record("" + i))
            .sink(FlowKafka.send(this.producer))
        );
        assertEquals(IntStream.range(0, 100).mapToObj(i -> "" + i).collect(Collectors.toSet()), this.producer.history().stream().map(record -> new String(record.value())).collect(Collectors.toSet()));
        assertEquals(100, this.producer.history().size());
    }

    @ParameterizedTest @EnumSource
    void sendsSeveralInOrder(Runner runner) throws Exception
    {
        runner.run(Flow.from(() -> IntStream.range(0, 100).mapToObj(i -> record("" + i)).toList()).sink(FlowKafka.sendAll(this.producer)));
        assertEquals(IntStream.range(0, 100).mapToObj(i -> "" + i).toList(), this.producer.history().stream().map(record -> new String(record.value())).toList());
        runner.run(Flow.from(() -> List.<ProducerRecord<byte[], byte[]>>of()).sink(FlowKafka.sendAll(this.producer)));
        assertEquals(100, this.producer.history().size());
    }

    @Test
    void waitsForTheBrokers() throws Exception
    {
        var one = CompletableFuture.runAsync(() -> load(() -> FlowKafka.send(this.slow).load(record("1"))));
        this.awaitSent(1);
        assertThrows(TimeoutException.class, () -> one.get(50, TimeUnit.MILLISECONDS));
        this.slow.completeNext();
        one.get();

        var several = CompletableFuture.runAsync(() -> load(() -> FlowKafka.sendAll(this.slow).load(List.of(record("2"), record("3")))));
        this.awaitSent(3);
        this.slow.completeNext();
        assertThrows(TimeoutException.class, () -> several.get(50, TimeUnit.MILLISECONDS));
        this.slow.completeNext();
        several.get();
    }

    @Test
    void aRecordThatIsRefused() throws Exception
    {
        var refusal = new RecordTooLargeException("made up");
        var one = CompletableFuture.supplyAsync(() -> assertThrows(Exception.class, () -> FlowKafka.send(this.slow).load(record("1"))));
        this.awaitSent(1);
        this.slow.errorNext(refusal);
        assertSame(refusal, one.get());

        var several = CompletableFuture.supplyAsync(() -> assertThrows(Exception.class, () -> FlowKafka.sendAll(this.slow).load(List.of(record("2"), record("3")))));
        this.awaitSent(3);
        this.slow.completeNext();
        this.slow.errorNext(refusal);
        assertSame(refusal, several.get());
    }

    @ParameterizedTest @EnumSource
    void refuses(Runner runner) throws Exception
    {
        var records = List.of(read(0, 12, "a", "1"), read(1, 34, null, "oops"), read(2, ConsumerRecord.NO_TIMESTAMP, "c", null));
        records.get(1).headers().add("trace", new byte[]{7});
        var numbers = Flow.stream(() -> new IterableGenerator<>(records))
            .pipe(record -> Integer.parseInt(new String(record.value()))).nonFatal(FlowKafka.refuse(this.producer, "refused"))
            .accumulate(List::copyOf)
            .collect()
        ;
        assertEquals(List.of(1), runner.run(numbers).get(numbers));

        assertEquals(2, this.producer.history().size());
        var second = this.producer.history().getFirst();
        assertEquals("refused", second.topic());
        assertNull(second.partition());
        assertNull(second.key());
        assertEquals(34, second.timestamp());
        assertEquals("oops", new String(second.value()));
        assertEquals(List.of("trace", "refused-because"), Arrays.stream(second.headers().toArray()).map(header -> header.key()).toList());
        assertEquals("java.lang.NumberFormatException: For input string: \"oops\"", new String(second.headers().lastHeader("refused-because").value()));
        /* The record is the flow's too */
        assertEquals(1, records.get(1).headers().toArray().length);

        var third = this.producer.history().getLast();
        assertArrayEquals("c".getBytes(), third.key());
        assertNull(third.value());
        assertNull(third.timestamp());
    }

    /* Nothing is put aside in silence: the record is read again by the next run */
    @ParameterizedTest @EnumSource
    void aRefusedRecordThatCantBeSent(Runner runner)
    {
        this.producer.sendException = new RecordTooLargeException("made up");
        var numbers = Flow.from(() -> read(0, 12, "a", "oops")).pipe(record -> Integer.parseInt(new String(record.value()))).nonFatal(FlowKafka.refuse(this.producer, "refused"));
        var failure = assertThrows(RunException.class, () -> runner.run(numbers));
        assertInstanceOf(RecordTooLargeException.class, failure.getCause());
        assertInstanceOf(NumberFormatException.class, failure.getCause().getSuppressed()[0]);
    }

    @Test
    void theKeyAndTheTimeOfARecord() throws Exception
    {
        assertEquals(FlowKafka.key().transform(read(0, 1, "a", "1")), FlowKafka.key().transform(read(5, 2, "a", "2")));
        assertNotEquals(FlowKafka.key().transform(read(0, 1, "a", "1")), FlowKafka.key().transform(read(0, 1, "b", "1")));
        assertNull(FlowKafka.key().transform(read(0, 1, null, "1")));
        assertEquals(Instant.ofEpochMilli(12), FlowKafka.time().transform(read(0, 12, "a", "1")));
    }

    /* A record is only committed once its item is done */
    @Test
    void settings()
    {
        var settings = FlowKafka.settings(Map.of("group.id", "shop", "enable.auto.commit", true));
        assertEquals(false, settings.get("enable.auto.commit"));
        assertEquals("earliest", settings.get("auto.offset.reset"));
        assertEquals("latest", FlowKafka.settings(Map.of("group.id", "shop", "auto.offset.reset", "latest")).get("auto.offset.reset"));
    }

    @Test
    void aGroupIsNeeded()
    {
        Map<String, Object> settings = Map.of("bootstrap.servers", "localhost:1");
        assertThrows(IllegalArgumentException.class, () -> FlowKafka.connect(settings, KafkaProperties.of(Duration.ZERO)));
        assertThrows(IllegalArgumentException.class, () -> FlowKafka.share(settings, KafkaProperties.of(Duration.ZERO), "orders"));
    }

    private void awaitSent(int count) throws InterruptedException
    {
        while (this.slow.history().size() < count)
            Thread.sleep(1);
    }

    private static ProducerRecord<byte[], byte[]> record(String value)
    {
        return new ProducerRecord<>("orders", value.getBytes());
    }

    private static ConsumerRecord<byte[], byte[]> read(long offset, long time, String key, String value)
    {
        return new ConsumerRecord<>("orders", 0, offset, time, TimestampType.CREATE_TIME, 0, 0, key == null ? null : key.getBytes(), value == null ? null : value.getBytes(), new RecordHeaders(), Optional.empty());
    }

    private interface Load
    {
        void run() throws Exception;
    }

    private static void load(Load load)
    {
        try {
            load.run();
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
