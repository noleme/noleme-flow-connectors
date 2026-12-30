package com.noleme.flow.connect.kafka.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.accumulator.Accumulator;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaSession;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Sends all the items of a stream at once, as {@link KafkaSendItem} does for one, and gives the number of items.
 */
public record KafkaSendItems<I>(
    KafkaSession kafka,
    String topic,
    @JsonPropertyDescription("The field to use as the key. Records with the same key stay in order") Optional<String> key
) implements Accumulator<I, Integer> {
    @Override
    public Integer accumulate(Collection<I> items) throws Exception
    {
        var records = items.stream().map(item -> KafkaSendItem.recordOf(item, this.topic, this.key)).toList();
        FlowKafka.<List<ProducerRecord<byte[], byte[]>>>sendAll(this.kafka.producer()).load(records);
        return items.size();
    }
}
