package com.noleme.flow.connect.kafka;

import com.noleme.flow.connect.support.Broker;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndOffsetsTest
{
    private static final TopicPartition ANSWERS = new TopicPartition("orders", 0);
    private static final TopicPartition LOST = new TopicPartition("orders", 1);
    private static final Set<TopicPartition> BOTH = Set.of(ANSWERS, LOST);

    private final Broker broker = new Broker().topic("orders", 2);

    /* The topic goes on without it after a minute, and with it once it answers */
    private static final long GIVE_UP_AFTER = KafkaProperties.DEFAULT.giveUpAfter().toMillis();

    @Test
    void aPartitionThatDoesntAnswer()
    {
        var consumer = this.broker.consumer();
        consumer.assign(BOTH);
        var ends = new EndOffsets(consumer, KafkaProperties.DEFAULT);
        assertEquals(BOTH, ends.read(BOTH, 0));

        this.broker.lose("orders", 1, true);
        assertEquals(Set.of(ANSWERS), ends.read(BOTH, 0));
        assertEquals(Set.of(ANSWERS), ends.read(BOTH, GIVE_UP_AFTER - 1));
        assertEquals(BOTH, ends.read(BOTH, GIVE_UP_AFTER));
        assertTrue(ends.isLost(LOST), "what it has isn't known all the same");

        this.broker.lose("orders", 1, false);
        this.broker.send("orders", 1, "new");
        assertEquals(Set.of(ANSWERS), ends.read(BOTH, 2 * GIVE_UP_AFTER));
        assertEquals(Set.of(), ends.read(Set.of(LOST), 2 * GIVE_UP_AFTER));
    }
}
