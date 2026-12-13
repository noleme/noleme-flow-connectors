package com.noleme.flow.connect.kafka;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import java.util.Set;

/**
 * Asks the brokers which partitions have nothing left to read. The consumer's own lag doesn't tell: it's as old as the last
 * records that came.
 * <p>
 * A partition that doesn't answer is asked apart from the others, and less often, so that they don't wait for it each time.
 */
final class EndOffsets
{
    private final Consumer<byte[], byte[]> consumer;
    /* Those that don't answer, with the time they were lost. The one that was asked last is at the end */
    private final SequencedMap<TopicPartition, Long> lost = new LinkedHashMap<>();
    private long nextTry;

    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    private static final long TRY_EVERY = Duration.ofSeconds(1).toMillis();
    /* The time for another broker to take over. Later than that, the topic goes on without the partition */
    static final long GIVE_UP_AFTER = Duration.ofMinutes(1).toMillis();
    private static final Logger logger = LoggerFactory.getLogger(EndOffsets.class);

    EndOffsets(Consumer<byte[], byte[]> consumer)
    {
        this.consumer = consumer;
    }

    /**
     * @return those that have nothing left to read, along with those that haven't answered for too long
     */
    Set<TopicPartition> read(Collection<TopicPartition> partitions, long now)
    {
        var read = new HashSet<TopicPartition>();
        this.tryLost(read, now);
        var others = partitions.stream().filter(partition -> !this.lost.containsKey(partition) && !read.contains(partition)).toList();
        /* One that doesn't answer fails the request for all */
        if (!others.isEmpty() && !this.ask(others, read))
            others.stream().filter(partition -> !this.ask(List.of(partition), read)).forEach(partition -> this.lose(partition, now));

        this.lost.forEach((partition, since) -> {
            if (now - since >= GIVE_UP_AFTER)
                read.add(partition);
        });
        read.retainAll(partitions);
        return read;
    }

    /**
     * A record came of that partition.
     */
    void found(TopicPartition partition)
    {
        if (this.lost.remove(partition) != null)
            logger.info("{} answers again", partition);
    }

    /**
     * The partitions went to another consumer.
     */
    void forget()
    {
        this.lost.clear();
    }

    private void lose(TopicPartition partition, long now)
    {
        this.lost.put(partition, now);
        this.nextTry = now + TRY_EVERY;
        logger.warn("{} doesn't answer: its topic waits for it, for {} s at most", partition, GIVE_UP_AFTER / 1000);
    }

    /* Until one still doesn't answer */
    private void tryLost(Set<TopicPartition> read, long now)
    {
        while (!this.lost.isEmpty() && now >= this.nextTry)
        {
            var partition = this.lost.firstEntry().getKey();
            if (this.ask(List.of(partition), read))
                this.found(partition);
            else
            {
                this.lost.putLast(partition, this.lost.get(partition));
                this.nextTry = now + TRY_EVERY;
            }
        }
    }

    private boolean ask(Collection<TopicPartition> partitions, Set<TopicPartition> read)
    {
        try {
            var ends = this.consumer.endOffsets(partitions, TIMEOUT);
            for (var partition : partitions)
            {
                if (this.consumer.position(partition, TIMEOUT) >= ends.get(partition))
                    read.add(partition);
            }
            return true;
        }
        catch (TimeoutException _) {
            return false;
        }
    }
}
