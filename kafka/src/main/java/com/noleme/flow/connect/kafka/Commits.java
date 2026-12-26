package com.noleme.flow.connect.kafka;

import org.apache.kafka.clients.consumer.CommitFailedException;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.RetriableException;
import org.apache.kafka.common.errors.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Where the next run starts, for each partition: at its first record that isn't done.
 * <p>
 * The brokers forget what a group committed after a week, even if it's still reading: each commit has all of the partitions, those
 * with nothing new included, and there is one from time to time even if nothing changed.
 */
final class Commits
{
    private final Consumer<byte[], byte[]> consumer;
    private final boolean isShared;

    /* What the thread that polls shares with those of the flow, under the lock of this object */
    private final Map<TopicPartition, CommitPoint> points = new HashMap<>();

    /* What only the thread that polls uses, and the one that closes after it */
    private Map<TopicPartition, OffsetAndMetadata> committed = Map.of();
    private Optional<Exception> failure = Optional.empty();
    private boolean isUnderWay;
    /* Whether the last commit failed: only the first of a series is told */
    private boolean isLate;
    private long next;
    private long nextRefresh;

    private static final long COMMIT_EVERY = Duration.ofMillis(100).toMillis();
    static final long REFRESH_EVERY = Duration.ofHours(1).toMillis();
    private static final Duration LAST_COMMIT_TIMEOUT = Duration.ofSeconds(10);
    /* Short, as a broker that is lost would hold each run that ends */
    private static final Duration LAST_POSITIONS_TIMEOUT = Duration.ofSeconds(1);
    private static final Logger logger = LoggerFactory.getLogger(Commits.class);

    /**
     * @param isShared whether other instances may take the partitions over, and read again what can't be committed here
     */
    Commits(Consumer<byte[], byte[]> consumer, boolean isShared)
    {
        this.consumer = consumer;
        this.isShared = isShared;
    }

    /**
     * What comes before the first record that came of a partition is done.
     */
    synchronized void startAt(TopicPartition partition, long offset)
    {
        this.points.putIfAbsent(partition, new CommitPoint(offset));
    }

    /**
     * Same as {@link #startAt} for partitions that nothing came of: the consumer hasn't moved from where it started.
     */
    void start(Collection<TopicPartition> partitions)
    {
        this.start(partitions, Duration.ZERO);
    }

    /**
     * Same as {@link #start}, before {@link #commitLast}: no poll comes after it to find those that aren't known yet.
     */
    void startLast(Collection<TopicPartition> partitions)
    {
        this.start(partitions, LAST_POSITIONS_TIMEOUT);
    }

    /**
     * @param timeout for all of them
     */
    private void start(Collection<TopicPartition> partitions, Duration timeout)
    {
        long start = System.nanoTime();
        for (var partition : this.unknown(partitions))
        {
            var left = timeout.minusNanos(System.nanoTime() - start);
            try {
                this.startAt(partition, this.consumer.position(partition, left.isNegative() ? Duration.ZERO : left));
            }
            /* The polls find it, maybe later: its broker may be lost */
            catch (TimeoutException _) {
            }
        }
    }

    private synchronized List<TopicPartition> unknown(Collection<TopicPartition> partitions)
    {
        return partitions.stream().filter(partition -> !this.points.containsKey(partition)).toList();
    }

    /**
     * A record is given to the flow.
     *
     * @return what to run once it's done
     */
    synchronized Runnable give(TopicPartition partition, long offset)
    {
        /* The partition may be taken back and come again meanwhile: what was given before doesn't count then */
        var point = this.points.computeIfAbsent(partition, _ -> new CommitPoint(offset));
        point.open(offset);
        return () -> this.done(point, offset);
    }

    private synchronized void done(CommitPoint point, long offset)
    {
        point.done(offset);
    }

    /**
     * Commits what is done, without waiting for the answer. A failure that may pass is no reason to stop: the next commit has
     * everything that this one had.
     */
    void commit(long now)
    {
        if (this.failure.isPresent())
            throw new IllegalStateException("what was read can't be committed", this.failure.get());
        if (this.isUnderWay || now < this.next)
            return;
        var offsets = this.offsets();
        if (offsets.isEmpty() || offsets.equals(this.committed) && now < this.nextRefresh)
            return;
        this.isUnderWay = true;
        this.next = now + COMMIT_EVERY;
        this.consumer.commitAsync(offsets, (_, error) -> {
            this.isUnderWay = false;
            switch (error)
            {
                case null -> {
                    this.committed = offsets;
                    this.nextRefresh = now + REFRESH_EVERY;
                    this.isLate = false;
                }
                case RetriableException passing -> {
                    if (!this.isLate)
                        logger.warn("What was read can't be committed for the time being, and will be later: {}", passing.toString());
                    this.isLate = true;
                }
                /* Another instance has the partitions by then: it reads them again */
                case CommitFailedException _ when this.isShared -> {}
                default -> this.failure = Optional.of(error);
            }
        });
    }

    /**
     * Same as {@link #commit}, before the partitions go: it waits for the answer.
     */
    void commitLast()
    {
        var offsets = this.offsets();
        if (offsets.equals(this.committed))
            return;
        try {
            this.consumer.commitSync(offsets, LAST_COMMIT_TIMEOUT);
        }
        catch (CommitFailedException | RetriableException e) {
            if (!this.isShared)
                throw e;
            logger.warn("What was read last can't be committed: another instance reads it again: {}", e.toString());
        }
    }

    /**
     * The partitions went to another consumer.
     */
    synchronized void forget()
    {
        this.points.clear();
        this.committed = Map.of();
    }

    private synchronized Map<TopicPartition, OffsetAndMetadata> offsets()
    {
        var offsets = new HashMap<TopicPartition, OffsetAndMetadata>();
        this.points.forEach((partition, point) -> offsets.put(partition, new OffsetAndMetadata(point.offset())));
        return offsets;
    }

    /**
     * What to commit for a partition: its lowest offset that isn't done. Items finish in any order.
     */
    private static final class CommitPoint
    {
        private final TreeSet<Long> open = new TreeSet<>();
        private long end;

        CommitPoint(long start)
        {
            this.end = start;
        }

        void open(long offset)
        {
            this.open.add(offset);
            this.end = offset + 1;
        }

        void done(long offset)
        {
            this.open.remove(offset);
        }

        long offset()
        {
            return this.open.isEmpty() ? this.end : this.open.first();
        }
    }
}
