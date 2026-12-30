package com.noleme.flow.connect.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.OptionalLong;

/**
 * What came of a partition and isn't given yet, and how far in time the partition is.
 * <p>
 * A record that is far ahead of those before it either follows a pause, or comes from a clock that is wrong. It waits until
 * something tells which.
 */
final class PartitionQueue
{
    private final Deque<Positioned> records = new ArrayDeque<>();
    /* The latest time that came, apart from that of a last record that is far ahead */
    /* shortcut: a clock that is wrong by less goes unnoticed, as do several records in a row from one that is wrong by more. Change
       KafkaProperties.farAhead once the records of a partition are out of order by more than that */
    private final long farAway;
    private long known = NONE;
    private OptionalLong farAhead = OptionalLong.empty();
    /* What it was behind of when nothing was left to read */
    private long readUpTo = NONE;
    private long lastCame;

    private static final long NONE = Long.MIN_VALUE;

    /**
     * @param now in milliseconds, as all of the times here
     */
    PartitionQueue(long now, Duration farAhead)
    {
        this.farAway = farAhead.toMillis();
        this.lastCame = now;
    }

    void add(ConsumerRecord<byte[], byte[]> record, long now)
    {
        long time = record.timestamp();
        this.lastCame = now;
        /* It had something older after all, and what comes next may be too */
        if (time < this.readUpTo)
            this.readUpTo = NONE;
        /* This one tells what the last one was: a clock that is wrong, unless both are about as far */
        if (this.farAhead.isPresent())
            this.settle(this.farAhead.getAsLong() <= time + this.farAway ? this.farAhead.getAsLong() : Math.max(this.known, time));
        boolean isFarAhead = time > (this.known == NONE ? now : this.known) + this.farAway;
        this.farAhead = isFarAhead ? OptionalLong.of(time) : OptionalLong.empty();
        if (!isFarAhead)
            this.known = Math.max(this.known, time);
        this.records.add(new Positioned(record, this.known));
    }

    /**
     * A last record that is far ahead was right to be, if it's not after that time.
     */
    void believe(long time)
    {
        if (this.isDoubtfulBy(time))
            this.settle(this.farAhead.getAsLong());
    }

    /**
     * Nothing is left to read of it: what comes next isn't expected to be older than what came of the others by then.
     */
    void readUpTo(long time)
    {
        this.readUpTo = Math.max(this.readUpTo, time);
    }

    /**
     * @return whether it has nothing to give for the time being
     */
    boolean isQuiet()
    {
        return this.records.isEmpty() || this.records.size() == 1 && this.farAhead.isPresent();
    }

    long lastCame()
    {
        return this.lastCame;
    }

    boolean isSilentSince(long time)
    {
        return this.lastCame <= time;
    }

    /**
     * @return whether its last record waits for a proof, and isn't after that time
     */
    boolean isDoubtfulBy(long time)
    {
        return this.farAhead.isPresent() && this.farAhead.getAsLong() <= time;
    }

    int size()
    {
        return this.records.size();
    }

    /**
     * @return how far it is with the next record it gives
     */
    long position()
    {
        return this.records.getFirst().position();
    }

    /**
     * @return how far it is, when it has nothing to give
     */
    long reached()
    {
        return Math.max(this.known, this.readUpTo);
    }

    long known()
    {
        return this.known;
    }

    ConsumerRecord<byte[], byte[]> remove()
    {
        return this.records.removeFirst().record();
    }

    private void settle(long position)
    {
        this.known = position;
        this.farAhead = OptionalLong.empty();
        this.records.add(new Positioned(this.records.removeLast().record(), position));
    }

    /**
     * @param position how far the partition is with it: a record that is older than the one before it comes no earlier
     */
    private record Positioned(ConsumerRecord<byte[], byte[]> record, long position) {}
}
