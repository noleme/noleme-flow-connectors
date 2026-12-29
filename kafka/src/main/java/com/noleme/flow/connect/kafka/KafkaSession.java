package com.noleme.flow.connect.kafka;

import com.noleme.flow.actor.extractor.Extractor;
import org.apache.kafka.clients.producer.Producer;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the steps of a run share: each one that reads opens a consumer, and the producer is opened when a step first sends something.
 */
public final class KafkaSession implements AutoCloseable
{
    private final Function<KafkaTopic, Extractor<KafkaReader>> reader;
    private final Supplier<Producer<byte[], byte[]>> connect;
    private Producer<byte[], byte[]> producer;

    public KafkaSession(Function<KafkaTopic, Extractor<KafkaReader>> reader, Supplier<Producer<byte[], byte[]>> connect)
    {
        this.reader = reader;
        this.connect = connect;
    }

    public Extractor<KafkaReader> reader(KafkaTopic topic)
    {
        return this.reader.apply(topic);
    }

    /** It is closed with the session, which waits for what is still being sent. */
    public synchronized Producer<byte[], byte[]> producer()
    {
        if (this.producer == null)
            this.producer = this.connect.get();
        return this.producer;
    }

    @Override
    public synchronized void close()
    {
        if (this.producer != null)
            this.producer.close();
    }
}
