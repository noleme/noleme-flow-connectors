package com.noleme.flow.connect.kafka.slice;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaSession;
import com.noleme.flow.connect.kafka.KafkaTopic;
import com.noleme.flow.slice.Slice;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.util.function.UnaryOperator;



/**
 * Streams the records of a topic as they arrive, until the run is stopped.
 */
public final class KafkaStreamTopic extends Slice<Void, FlowOut<byte[]>>
{
    private final KafkaSession kafka;
    private final KafkaTopic topic;
    private final UnaryOperator<Generator<ConsumerRecord<byte[], byte[]>>> through;

    public KafkaStreamTopic(KafkaSession kafka, @JsonUnwrapped KafkaTopic topic)
    {
        this(kafka, topic, records -> records);
    }

    private KafkaStreamTopic(KafkaSession kafka, KafkaTopic topic, UnaryOperator<Generator<ConsumerRecord<byte[], byte[]>>> through)
    {
        super("stream topic");
        this.kafka = kafka;
        this.topic = topic;
        this.through = through;
    }

    /** The same, with its records going through that, such as something that can stop them. */
    public KafkaStreamTopic through(UnaryOperator<Generator<ConsumerRecord<byte[], byte[]>>> other)
    {
        return new KafkaStreamTopic(this.kafka, this.topic, other);
    }

    @Override
    protected FlowOut<byte[]> define(Void none)
    {
        return TopicValues.of(this.kafka, this.topic, FlowKafka.read(this.topic.topic()), this.through);
    }
}
