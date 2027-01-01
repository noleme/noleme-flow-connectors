package com.noleme.flow.connect.kafka.slice;

import com.noleme.flow.Endable;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaProperties;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.kafka.KafkaSession;
import com.noleme.flow.connect.kafka.KafkaTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.util.function.UnaryOperator;



/**
 * The values of a topic, read as its settings tell.
 */
final class TopicValues
{
    private TopicValues() {}

    /**
     * @param records {@link FlowKafka#read} or {@link FlowKafka#readAvailable}
     * @param through what they go through
     */
    static FlowOut<byte[]> of(
        KafkaSession kafka,
        KafkaTopic topic,
        Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> records,
        UnaryOperator<Generator<ConsumerRecord<byte[], byte[]>>> through
    ) {
        var reader = Flow.open(kafka.reader(topic)).name("consumer");
        var all = topic.timed() ? FlowKafka.withClock(records) : records;
        Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> some = from -> {
            var given = all.transform(from);
            return through.apply(topic.limit().isPresent() ? new Limited(given, topic.limit().get()) : given);
        };
        /* A topic that brought nothing in this run has no time: long enough to connect, and read its first records */
        var idleAfter = KafkaProperties.DEFAULT.giveUpAfter();
        return topic.timed()
            ? reader.pipe(new KafkaReadTopic<>(some, bytes -> bytes, Watermarks.bounded(topic.late()).idleAfter(idleAfter), topic.atOnce()))
            : reader.stream(some).setMaxParallelism(topic.atOnce(), FlowKafka.key()).pipe(ConsumerRecord::value)
        ;
    }

    /** Stops after that many records, as if there was nothing more for now. */
    private static final class Limited implements Generator<ConsumerRecord<byte[], byte[]>>, Endable, AutoCloseable
    {
        private final Generator<ConsumerRecord<byte[], byte[]>> records;
        private int left;

        private Limited(Generator<ConsumerRecord<byte[], byte[]>> records, int limit)
        {
            this.records = records;
            this.left = limit;
        }

        @Override
        public Next<ConsumerRecord<byte[], byte[]>> next() throws Exception
        {
            if (this.left == 0)
                return Next.stop();
            var next = this.records.next();
            if (next instanceof Next.Item<ConsumerRecord<byte[], byte[]>>(var record, _) && !FlowKafka.isTime().transform(record))
                this.left--;
            return next;
        }

        /** Those of a topic can always be told. */
        @Override
        public void end()
        {
            ((Endable) this.records).end();
        }

        @Override
        public void close() throws Exception
        {
            if (this.records instanceof AutoCloseable closeable)
                closeable.close();
        }
    }
}
