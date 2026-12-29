package com.noleme.flow.connect.samples;

import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.kafka.KafkaProperties;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.support.Broker;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What the samples read, and what they should make of it.
 */
final class Orders
{
    static final Order A = new Order("1", "ada", 1_500, Instant.parse("2026-12-23T08:10:00Z"));
    static final Order B = new Order("2", "bob", 200, Instant.parse("2026-12-23T08:50:00Z"));
    static final Order C = new Order("3", "ada", 2_000, Instant.parse("2026-12-23T09:05:00Z"));
    static final Map<String, Long> TOTALS = Map.of("ada", 3_500L, "bob", 200L);

    private Orders() {}

    static byte[] json(Object value) throws Exception
    {
        return FlowJson.write().transform(value);
    }

    static byte[] lines(Order... orders)
    {
        return Arrays.stream(orders).map(order -> {
            try {
                return new String(json(order));
            }
            catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).collect(Collectors.joining("\n")).getBytes();
    }

    static byte[] gzip(Order... orders) throws Exception
    {
        return FlowGzip.compress().transform(json(List.of(orders)));
    }

    static Extractor<KafkaReader> connect(Broker broker)
    {
        return () -> new KafkaReader(broker.consumer(), KafkaProperties.of(Duration.ZERO));
    }
}
