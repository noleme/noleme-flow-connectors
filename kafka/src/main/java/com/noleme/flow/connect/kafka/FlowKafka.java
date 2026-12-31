package com.noleme.flow.connect.kafka;

import com.noleme.flow.DeadLetter;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.actor.transformer.Transformer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.RangeAssignor;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Kafka topics. Records are read and written as bytes: what they hold is decoded by a step of the flow, whose failures can
 * then be handled one record at a time.
 */
public final class FlowKafka
{
    private static final String REFUSED_BECAUSE = "refused-because";

    private FlowKafka() {}

    /**
     * Reads topics, for {@code Flow.open}: each run has a consumer of its own, which all of its topics share. It reads them
     * whole: two instances of a flow that run at the same time both handle every record, even with the same group. Use
     * {@link #share} for them to share the work.
     *
     * @param settings the client's own, among which {@code bootstrap.servers} and {@code group.id}. A group that has read
     *                 nothing yet starts with the oldest records, unless {@code auto.offset.reset} says otherwise. Twice
     *                 {@code max.poll.records} are kept in memory for each partition, or a little more: large ones need a lower one
     * @param properties {@link KafkaProperties#of}, with how long to wait for a partition that has nothing new
     */
    public static Extractor<KafkaReader> connect(Map<String, Object> settings, KafkaProperties properties)
    {
        var all = settings(settings);
        return () -> new KafkaReader(consumer(all), properties.keeping(enough(all)));
    }

    /**
     * Same as {@link #connect}, for several instances of a flow that share the work: each gets some of the partitions of these
     * topics. When one comes or goes, the partitions are dealt again: the streams start over, and what wasn't done is read again
     * by the instance that has it then. The group waits meanwhile for what is in progress in each.
     * <p>
     * Topics that are joined have to be shared together, in one call. They need the same number of partitions, and what
     * matches has to be in partitions with the same number, which is so if both are written with the same key. The run fails if
     * the numbers differ, or if a shared topic is joined with a stream that can't start over, such as a topic that each instance
     * reads whole. {@code Window.soFar} can read the last record of such a topic.
     * <p>
     * An instance only sees the records of its partitions, so a total by hour needs both the hour and the partition as its key.
     *
     * @param topics those that the instances share. The flow has to read each of them
     */
    public static Extractor<KafkaReader> share(Map<String, Object> settings, KafkaProperties properties, String... topics)
    {
        if (topics.length == 0)
            throw new IllegalArgumentException("topics cannot be empty: which ones do the instances share?");
        refuseOther(settings, ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG, RangeAssignor.class.getName(), "it deals the partitions with the same number of each topic to the same instance");
        refuseOther(settings, ConsumerConfig.GROUP_PROTOCOL_CONFIG, "classic", "the other one lets the brokers choose how partitions are dealt");
        var all = settings(settings);
        all.put(ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG, RangeAssignor.class.getName());
        all.put(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "classic");
        var shared = Set.of(topics);
        return () -> new KafkaReader(consumer(all), properties.keeping(enough(all)), shared);
    }

    private static void refuseOther(Map<String, Object> settings, String name, String expected, String why)
    {
        var value = settings.get(name);
        if (value != null && !value.toString().equalsIgnoreCase(expected))
            throw new IllegalArgumentException(name + " can only be " + expected + " for shared topics, which is so if it's left out. Got " + value + ", but " + why);
    }

    /** So that a partition has some while the next ones come. */
    static int enough(Map<String, Object> settings)
    {
        return 2 * Integer.parseInt(settings.getOrDefault(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, ConsumerConfig.DEFAULT_MAX_POLL_RECORDS).toString());
    }

    private static KafkaConsumer<byte[], byte[]> consumer(Map<String, Object> settings)
    {
        return new KafkaConsumer<>(settings, new ByteArrayDeserializer(), new ByteArrayDeserializer());
    }

    static Map<String, Object> settings(Map<String, Object> settings)
    {
        if (!settings.containsKey(ConsumerConfig.GROUP_ID_CONFIG))
            throw new IllegalArgumentException("group.id is missing: what was read is committed under it");
        var all = new HashMap<>(settings);
        all.putIfAbsent(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        /* A broker answers in order: what the reader asks waits for the end of the last fetch, half a second by default */
        all.putIfAbsent(ConsumerConfig.FETCH_MAX_WAIT_MS_CONFIG, 20);
        /* A partition that is added to a topic has to be found before anything much is written to it, five minutes by default */
        all.putIfAbsent(ConsumerConfig.METADATA_MAX_AGE_CONFIG, 10_000);
        /* A record is committed once its item is done, whatever the settings say */
        all.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        return all;
    }

    /**
     * Streams the records of a topic, endlessly, starting after the last ones that were committed. The oldest go first,
     * across its partitions.
     */
    public static Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> read(String topic)
    {
        return reader -> reader.read(topic);
    }

    /**
     * Same as {@link #read}, for a job that runs every hour, say: it stops once there is nothing more to read for the time
     * being. The next run goes on from there.
     */
    public static Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> readAvailable(String topic)
    {
        return reader -> reader.readAvailable(topic);
    }

    /**
     * Same records, and the time while nothing comes, for a topic that is quiet: otherwise a window stays open until a newer record
     * comes, and a join waits for one. It goes on with the clock from the time of the last record, once the brokers have nothing left.
     * <p>
     * A time is a record without a key nor a value, which {@link #isTime} tells. The flow has to leave it out right after
     * {@code timed}.
     *
     * @param records {@link #read}. What {@link #readAvailable} gives stays the same, as it stops instead
     */
    public static Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> withClock(Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> records)
    {
        return reader -> reader.withClock(records.transform(reader));
    }

    /**
     * Whether a record is one of the times of {@link #withClock}, for {@code interruptIf}.
     */
    public static Transformer<ConsumerRecord<byte[], byte[]>, Boolean> isTime()
    {
        return record -> record.partition() < 0;
    }

    /**
     * The key of a record, for {@code setMaxParallelism}: those with the same one are handled in order, and those without
     * one in any.
     */
    public static Transformer<ConsumerRecord<byte[], byte[]>, Object> key()
    {
        return record -> record.key() == null ? null : ByteBuffer.wrap(record.key());
    }

    /**
     * When a record was written to its topic, or happened: it depends on the topic.
     */
    public static Transformer<ConsumerRecord<byte[], byte[]>, Instant> time()
    {
        return record -> Instant.ofEpochMilli(record.timestamp());
    }

    /**
     * Sends a record, and waits until the brokers have it: one that they refuse fails. That takes a few milliseconds each, which
     * only suits a stream with a high {@code maxParallelism}, or few records: {@link #sendAll} is for the others.
     */
    public static Loader<ProducerRecord<byte[], byte[]>> send(Producer<byte[], byte[]> producer)
    {
        return record -> await(producer.send(record));
    }

    /**
     * Same as {@link #send}, for several records at a time, which is a lot faster than one after the other.
     */
    public static <C extends Collection<ProducerRecord<byte[], byte[]>>> Loader<C> sendAll(Producer<byte[], byte[]> producer)
    {
        return records -> {
            List<Future<RecordMetadata>> sent = records.stream().map(producer::send).toList();
            for (var record : sent)
                await(record);
        };
    }

    /**
     * Sends the records that a step fails on to another topic, for {@code nonFatal(…)}, or for {@code failures(…).sink(…)} if only
     * some of them go there. They are as they came, their time included, so that topic has to keep records for longer than the
     * oldest one that is read. A header, {@value #REFUSED_BECAUSE}, tells why the step failed.
     */
    public static Loader<DeadLetter<ConsumerRecord<byte[], byte[]>>> refuse(Producer<byte[], byte[]> producer, String topic)
    {
        var send = send(producer);
        return letter -> {
            var record = letter.value();
            /* The producer refuses the time of a record that has none */
            var time = record.timestamp() == ConsumerRecord.NO_TIMESTAMP ? null : record.timestamp();
            var refused = new ProducerRecord<>(topic, null, time, record.key(), record.value(), record.headers());
            refused.headers().add(REFUSED_BECAUSE, letter.cause().toString().getBytes(StandardCharsets.UTF_8));
            send.load(refused);
        };
    }

    private static void await(Future<RecordMetadata> sent) throws Exception
    {
        try {
            sent.get();
        }
        catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
    }
}
