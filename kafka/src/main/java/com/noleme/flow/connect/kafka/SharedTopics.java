package com.noleme.flow.connect.kafka;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The topics that a reader shares with the other instances of its group. Each time one comes or goes, the group takes all of
 * their partitions back, then deals them again.
 * <p>
 * Records that go together have to be in partitions with the same number, and those have to go to the same instance. It checks
 * both, as records would lose their matches without a word otherwise.
 */
final class SharedTopics implements ConsumerRebalanceListener
{
    private final Set<String> names;
    private final Consumer<byte[], byte[]> consumer;
    private final KafkaReader reader;
    private final Set<TopicPartition> assigned = new HashSet<>();
    private boolean isSubscribed;

    private static final Logger logger = LoggerFactory.getLogger(SharedTopics.class);

    SharedTopics(Set<String> names, Consumer<byte[], byte[]> consumer, KafkaReader reader)
    {
        this.names = names;
        this.consumer = consumer;
        this.reader = reader;
    }

    /**
     * To call before each poll. The polls do the rest.
     */
    void subscribe()
    {
        if (!this.isSubscribed)
            this.consumer.subscribe(this.names, this);
        this.isSubscribed = true;
    }

    @Override
    public void onPartitionsRevoked(Collection<TopicPartition> partitions)
    {
        if (partitions.isEmpty())
            return;
        if (!this.assigned.equals(Set.copyOf(partitions)))
            throw new IllegalStateException("the group takes " + partitions + " back, and not the rest: its topics start over together, so partition.assignment.strategy can only be RangeAssignor");
        this.reader.takeBack(true);
        this.assigned.clear();
    }

    @Override
    public void onPartitionsLost(Collection<TopicPartition> partitions)
    {
        logger.warn("The group went on without this instance, which kept it waiting for too long: what isn't committed is read again by another one");
        this.reader.takeBack(false);
        this.assigned.clear();
    }

    @Override
    public void onPartitionsAssigned(Collection<TopicPartition> partitions)
    {
        this.assigned.addAll(partitions);
        this.check();
        logger.info("This instance has {}", this.assigned.stream().map(TopicPartition::toString).sorted().toList());
        this.reader.take(partitions);
    }

    private void check()
    {
        var counts = new TreeMap<String, Integer>();
        this.names.forEach(name -> counts.put(name, this.consumer.partitionsFor(name).size()));
        if (Set.copyOf(counts.values()).size() > 1)
            throw new IllegalStateException("the shared topics don't have the same number of partitions, so the records that match can be in different ones: " + counts);

        var numbers = new TreeMap<String, Set<Integer>>();
        this.names.forEach(name -> numbers.put(name, this.assigned.stream().filter(partition -> partition.topic().equals(name)).map(TopicPartition::partition).collect(Collectors.toCollection(TreeSet::new))));
        if (Set.copyOf(numbers.values()).size() > 1)
            throw new IllegalStateException("the group gives this instance different partitions of each topic, so partition.assignment.strategy can only be RangeAssignor: " + numbers);
    }
}
