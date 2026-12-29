package com.noleme.flow.connect.kafka.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaSession;
import com.noleme.flow.connect.module.item.Items;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.util.Optional;

/**
 * Sends an item as a record. Texts and bytes are sent as they are, anything else as JSON.
 */
public record KafkaSendItem<I>(
    KafkaSession kafka,
    String topic,
    @JsonPropertyDescription("The field to use as the key. Records with the same key stay in order") Optional<String> key
) implements Loader<I>
{
    @Override
    public void load(I item) throws Exception
    {
        FlowKafka.send(this.kafka.producer()).load(recordOf(item, this.topic, this.key));
    }

    static ProducerRecord<byte[], byte[]> recordOf(Object item, String topic, Optional<String> key)
    {
        return new ProducerRecord<>(topic, key.map(name -> Items.bytes(Items.requireKey(item, name))).orElse(null), Items.bytes(item));
    }
}
