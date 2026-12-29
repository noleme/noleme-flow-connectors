package com.noleme.flow.connect.kafka.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.slice.Slice;
import org.apache.kafka.clients.consumer.ConsumerRecord;

/**
 * Streams the values of a topic, by the time of their records, so that windows can be used on them. A window closes even if the topic
 * is quiet by then.
 */
public final class KafkaReadTopic<T> extends Slice<FlowOut<KafkaReader>, FlowOut<T>>
{
    private final Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> records;
    private final Transformer<byte[], T> parse;
    private final Watermarks watermarks;
    private final int maxParallelism;

    /**
     * @param records {@link FlowKafka#read} or {@link FlowKafka#readAvailable}
     * @param parse reads the value of a record, e.g. {@code FlowJson.parseBytes(Order.class)}
     * @param watermarks how late a record may be, and after how long a silent topic stops holding back the others
     * @param maxParallelism how many records are handled at once, those with the same key in order
     */
    public KafkaReadTopic(
        Transformer<KafkaReader, Generator<ConsumerRecord<byte[], byte[]>>> records,
        Transformer<byte[], T> parse,
        Watermarks watermarks,
        int maxParallelism
    )
    {
        super("read topic");
        this.records = records;
        this.parse = parse;
        this.watermarks = watermarks;
        this.maxParallelism = maxParallelism;
    }

    @Override
    protected FlowOut<T> define(FlowOut<KafkaReader> kafka)
    {
        return kafka.stream(FlowKafka.withClock(this.records)).setMaxParallelism(this.maxParallelism, FlowKafka.key())
            .timed(FlowKafka.time(), this.watermarks)
            .interruptIf(FlowKafka.isTime())
            .pipe(ConsumerRecord::value)
            .pipe(this.parse)
        ;
    }
}
