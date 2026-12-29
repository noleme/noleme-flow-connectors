package com.noleme.flow.connect.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * What came of a topic and isn't given yet. The oldest record goes first, whatever its partition: a timed stream would find
 * late those that come after a more recent one.
 * <p>
 * A partition that has nothing may still bring something older, so it holds the others back until nothing is left to read of
 * it, and it has been silent for long enough.
 */
final class TopicQueue
{
    private final String name;
    private final boolean isUntilCaughtUp;
    private final KafkaProperties properties;
    private final long idleAfter;
    private final long onItsWay;
    private final long betweenTimes;
    private final Map<TopicPartition, PartitionQueue> partitions = new HashMap<>();
    private boolean isCaughtUp;
    private boolean isClosed;
    /* Whether its stream got records of the partitions it has, and whether it has to start over since they were taken back */
    private boolean hasGiven;
    private boolean isStartingOver;
    /* Whether its stream tells the time while nothing comes, the last one, when that was, and whether it's still to be given */
    private boolean hasClock;
    private long time;
    private long timeKnownAt;
    private boolean isTimeNew;

    /**
     * @param isUntilCaughtUp whether it stops once nothing is left to read
     */
    TopicQueue(String name, boolean isUntilCaughtUp, KafkaProperties properties)
    {
        this.name = name;
        this.isUntilCaughtUp = isUntilCaughtUp;
        this.properties = properties;
        this.idleAfter = properties.idleAfter().toMillis();
        this.onItsWay = properties.onItsWay().toMillis();
        this.betweenTimes = properties.betweenTimes().toMillis();
    }

    String name()
    {
        return this.name;
    }

    void withClock()
    {
        this.hasClock = !this.isUntilCaughtUp;
    }

    void assign(Collection<TopicPartition> partitions, long now)
    {
        if (this.isClosed)
            return;
        partitions.forEach(partition -> this.partitions.put(partition, new PartitionQueue(now, this.properties.farAhead())));
    }

    /**
     * Its partitions went to other instances, or are about to. If its stream got any of their records, it starts over: older
     * ones may come of others.
     */
    void unassign()
    {
        this.partitions.clear();
        this.isCaughtUp = false;
        this.isTimeNew = false;
        this.isStartingOver |= this.hasGiven;
        this.hasGiven = false;
    }

    /**
     * Nothing more comes of any topic until its stream has gone back.
     */
    void startOver()
    {
        this.isStartingOver = !this.isClosed;
    }

    boolean isStartingOver()
    {
        return this.isStartingOver;
    }

    void startedOver()
    {
        this.isStartingOver = false;
    }

    boolean hasGiven()
    {
        return this.hasGiven;
    }

    void add(ConsumerRecord<byte[], byte[]> record, long now)
    {
        if (this.isClosed)
            return;
        this.isCaughtUp = false;
        this.isTimeNew = false;
        this.partitions.get(new TopicPartition(record.topic(), record.partition())).add(record, now);
    }

    /* shortcut: looks at each partition for each record, which allows 170,000 a second with 100 of them. A sorted queue, once a
       topic with as many has to catch up faster */
    Optional<ConsumerRecord<byte[], byte[]>> next()
    {
        /* A record isn't far ahead once the topic gets there */
        this.first().ifPresent(first -> this.partitions.values().forEach(partition -> partition.believe(first.position() + this.properties.farAhead().toMillis())));

        long reached = this.partitions.values().stream().filter(PartitionQueue::isQuiet).mapToLong(PartitionQueue::reached).min().orElse(Long.MAX_VALUE);
        var next = this.first().filter(partition -> partition.position() <= reached).map(PartitionQueue::remove);
        this.hasGiven |= next.isPresent();
        return next;
    }

    /**
     * @return the partitions that keep it from giving anything until the brokers say whether they have something left
     */
    List<TopicPartition> unknown(long now)
    {
        if (this.isClosed)
            return List.of();
        var first = this.first();
        /* Only the brokers know whether it's over, or whether a pause was one */
        if (first.isEmpty())
        {
            boolean isAsked = this.isUntilCaughtUp && !this.isCaughtUp || this.isTimeDue(now) || this.partitions.values().stream().anyMatch(partition -> partition.isDoubtfulBy(now));
            return isAsked ? List.copyOf(this.partitions.keySet()) : List.of();
        }
        return this.partitions.entrySet().stream()
            .filter(one -> one.getValue().isQuiet() && one.getValue().reached() < first.get().position() && one.getValue().isSilentSince(now - this.idleAfter))
            .map(Map.Entry::getKey)
            .toList()
        ;
    }

    /**
     * @param atEnd which of its partitions had nothing left to read
     * @param now when that was asked
     */
    void read(Collection<TopicPartition> atEnd, long now)
    {
        if (this.isClosed)
            return;
        var read = atEnd.stream().map(this.partitions::get).toList();
        boolean isAllRead = read.size() == this.partitions.size();
        if (isAllRead)
            read.forEach(partition -> partition.believe(now));
        this.isCaughtUp = isAllRead && this.first().isEmpty();

        /* A backlog goes through without asking again for each of its records: what is older than the silence would have come */
        long upTo = Math.max(this.latest(), now - this.idleAfter - this.onItsWay);
        read.stream().filter(partition -> partition.isSilentSince(now - this.idleAfter)).forEach(partition -> partition.readUpTo(upTo));
    }

    /**
     * Same as {@link #read}, once all of its partitions have answered that nothing is left: from its last record on, its time goes on as
     * much as the clock. That isn't the time of the clock, as its records may be old ones that are sent again.
     * <p>
     * How long the brokers didn't answer for doesn't count: what is sent meanwhile comes afterwards, with the time when it was sent.
     */
    void goOn(long now)
    {
        if (!this.isCaughtUp || !this.isTimeDue(now))
            return;
        boolean isFirst = this.lastCame() >= this.timeKnownAt;
        this.time = isFirst
            ? this.latest() - this.onItsWay + Math.min(now - this.lastCame(), this.idleAfter + this.onItsWay + this.betweenTimes)
            : this.time + Math.min(now - this.timeKnownAt, 2 * this.betweenTimes);
        this.timeKnownAt = now;
        this.isTimeNew = true;
    }

    /**
     * @return how far in time the topic is, once each time that it's known and nothing comes
     */
    OptionalLong time()
    {
        if (!this.isTimeNew)
            return OptionalLong.empty();
        this.isTimeNew = false;
        return OptionalLong.of(this.time);
    }

    private boolean isTimeDue(long now)
    {
        return this.hasClock && now - this.timeKnownAt >= this.betweenTimes && this.latest() != Long.MIN_VALUE && this.lastCame() < now - this.idleAfter - this.onItsWay;
    }

    private long latest()
    {
        return this.partitions.values().stream().mapToLong(PartitionQueue::known).max().orElse(Long.MIN_VALUE);
    }

    private long lastCame()
    {
        return this.partitions.values().stream().mapToLong(PartitionQueue::lastCame).max().orElseThrow();
    }

    boolean isOver()
    {
        return this.isUntilCaughtUp && this.isCaughtUp;
    }

    /**
     * @return how many records of a partition it has
     */
    int size(TopicPartition partition)
    {
        return this.partitions.get(partition).size();
    }

    boolean isClosed()
    {
        return this.isClosed;
    }

    void close()
    {
        this.isClosed = true;
        /* Its stream won't go back: the group would wait for it */
        this.hasGiven = false;
        this.isStartingOver = false;
        this.isTimeNew = false;
        this.partitions.clear();
    }

    /* The one whose turn it is, unless another has something older to bring */
    private Optional<PartitionQueue> first()
    {
        return this.partitions.values().stream().filter(partition -> !partition.isQuiet()).min(Comparator.comparingLong(PartitionQueue::position));
    }
}
