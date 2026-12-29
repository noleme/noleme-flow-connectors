package com.noleme.flow.connect.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The order in which the records of a topic are given. Times are in seconds.
 */
class TopicQueueTest
{
    private static final TopicPartition A = new TopicPartition("topic", 0);
    private static final TopicPartition B = new TopicPartition("topic", 1);
    /* Long after the records: none of them is in the future */
    private static final long NOW = 1_000_000;
    private static final int LATE = 30;

    private final TopicQueue queue = queue(false, 0);

    @Test
    void theOldestGoesFirst()
    {
        add(this.queue, A, 1, 4, 5);
        add(this.queue, B, 2, 3, 6);

        assertEquals(List.of(1, 2, 3, 4, 5), given(this.queue));
        /* A has nothing left, and may still bring a 5.5 */
        assertEquals(List.of(A), this.queue.unknown(NOW * 1000));
        this.queue.read(Set.of(A), NOW * 1000);
        assertEquals(List.of(6), given(this.queue));
    }

    @Test
    void aPartitionThatNeverHadAnythingHoldsTheOthersToo()
    {
        int time = (int) NOW;
        add(this.queue, A, time - 2, time - 1);
        assertEquals(List.of(), given(this.queue));
        this.queue.read(Set.of(B), NOW * 1000);
        assertEquals(List.of(time - 2, time - 1), given(this.queue));
        /* That was true when it was asked: it has to be asked again for what came since */
        add(this.queue, A, time);
        assertEquals(List.of(), given(this.queue));
        assertEquals(List.of(B), this.queue.unknown(NOW * 1000));
    }

    /* B is asked once, not for each part of the backlog of A that fits in memory */
    @Test
    void aBacklogGoesThroughBesideAnEmptyPartition()
    {
        var queue = queue(false, 15);
        long later = (NOW + 15) * 1000;
        int silentUpTo = (int) NOW - 1;
        add(queue, A, 1);
        queue.read(Set.of(B), later);
        assertEquals(List.of(1), given(queue));
        add(queue, A, 20, 30, silentUpTo - 10, silentUpTo, silentUpTo + 1);
        assertEquals(List.of(20, 30, silentUpTo - 10, silentUpTo), given(queue));
        assertEquals(List.of(B), queue.unknown(later));
    }

    /* Somebody writes old records to B after all: from then on, it's waited for again */
    @Test
    void aPartitionThatWasntReadAfterAll()
    {
        add(this.queue, A, 1, 20, 40);
        this.queue.read(Set.of(B), NOW * 1000);
        add(this.queue, B, 10);
        assertEquals(List.of(1, 10), given(this.queue));
        add(this.queue, B, 30);
        assertEquals(List.of(20, 30), given(this.queue));
        assertEquals(List.of(B), this.queue.unknown(NOW * 1000));
    }

    @Test
    void aSilenceHasToLast()
    {
        var queue = queue(false, 15);
        add(queue, A, 1);
        assertEquals(List.of(), queue.unknown(NOW * 1000));
        queue.read(Set.of(B), NOW * 1000);
        assertEquals(List.of(), given(queue));

        long later = (NOW + 15) * 1000;
        assertEquals(List.of(B), queue.unknown(later));
        queue.read(Set.of(B), later);
        assertEquals(List.of(1), given(queue));
    }

    /* 500 comes from a clock that is ahead: its partition isn't, and 3 isn't late */
    @Test
    void aWrongClockDoesntTakeItsPartitionAhead()
    {
        add(this.queue, A, 1, 500);
        add(this.queue, B, 1, 2, 3, 4);
        assertEquals(List.of(1, 1), given(this.queue));
        add(this.queue, A, 3);
        assertEquals(List.of(2, 500, 3, 3), given(this.queue));
    }

    @Test
    void aPauseIsOneOnceAnotherRecordIsAsFar()
    {
        add(this.queue, A, 1, 500);
        add(this.queue, B, 1, 2, 499);
        assertEquals(List.of(1, 1), given(this.queue));
        add(this.queue, A, 501);
        /* 499 is the last of B, and the topic gets there */
        assertEquals(List.of(2, 499), given(this.queue));
        this.queue.read(Set.of(B), NOW * 1000);
        assertEquals(List.of(500, 501), given(this.queue));
    }

    @Test
    void aPauseIsOneOnceNothingIsLeft()
    {
        add(this.queue, A, 1, 500);
        add(this.queue, B, 1);
        assertEquals(List.of(1, 1), given(this.queue));
        assertEquals(Set.of(A, B), Set.copyOf(this.queue.unknown(NOW * 1000)));
        this.queue.read(Set.of(A, B), NOW * 1000);
        assertEquals(List.of(500), given(this.queue));
    }

    @Test
    void aRecordFromTheFutureWaitsForAnother()
    {
        int future = (int) NOW + 100;
        add(this.queue, A, 1, future);
        add(this.queue, B, 1);
        given(this.queue);
        assertEquals(List.of(), this.queue.unknown(NOW * 1000));
        this.queue.read(Set.of(A, B), NOW * 1000);
        assertEquals(List.of(), given(this.queue));
    }

    /* A has a record every 70 seconds, and B one a second: each of A's is far ahead of the one before, and right to be */
    @Test
    void aSparsePartitionKeepsItsPlace()
    {
        var given = new ArrayList<Integer>();
        for (int time = 0; time <= 350; time++)
        {
            if (time % 70 == 0)
                add(this.queue, A, time);
            add(this.queue, B, time);
            given.addAll(given(this.queue));
            this.queue.read(this.queue.unknown(NOW * 1000), NOW * 1000);
            given.addAll(given(this.queue));
        }
        assertEquals(357, given.size());
        assertEquals(given.stream().sorted().toList(), given);
    }

    @Test
    void itIsOverOnceNothingIsLeft()
    {
        var queue = queue(true, 0);
        assertEquals(Set.of(A, B), Set.copyOf(queue.unknown(NOW * 1000)));
        add(queue, A, 1);
        queue.read(Set.of(B), NOW * 1000);
        assertFalse(queue.isOver());
        assertEquals(List.of(1), given(queue));
        queue.read(Set.of(A, B), NOW * 1000);
        assertTrue(queue.isOver());
        add(queue, B, 2);
        assertFalse(queue.isOver());
    }

    /* 200 is far ahead, and 190 comes just after it: that was a pause, and 200 goes after what B has before it */
    /* Its pause ends as the others get close: they don't wait for B to be asked */
    @Test
    void aPauseIsOneOnceTheOthersAreAsFar()
    {
        add(this.queue, B, 1, 100);
        add(this.queue, A, 50);
        assertEquals(List.of(1, 50), given(this.queue));
    }

    /* B got to 10, whatever came after */
    @Test
    void anOlderRecordDoesntTakeItsPartitionBack()
    {
        add(this.queue, B, 10, 5);
        this.queue.read(Set.of(A), NOW * 1000);
        assertEquals(List.of(10, 5), given(this.queue));
        add(this.queue, A, 8);
        assertEquals(List.of(8), given(this.queue));
    }

    @Test
    void itIsntOverWhileAPartitionHasSomethingLeft()
    {
        var queue = queue(true, 0);
        queue.read(Set.of(A), NOW * 1000);
        assertFalse(queue.isOver());
        queue.read(Set.of(A, B), NOW * 1000);
        assertTrue(queue.isOver());
    }

    /* 10 came at NOW: what is told goes on from 10, less the second that a record may take to come */
    @Test
    void itsTimeGoesOnWithTheClock()
    {
        this.queue.withClock();
        add(this.queue, A, 10);
        assertEquals(Set.of(B), Set.copyOf(this.queue.unknown(NOW * 1000)));
        this.queue.read(Set.of(B), NOW * 1000);
        assertEquals(List.of(10), given(this.queue));

        long later = (NOW + 2) * 1000;
        assertEquals(Set.of(A, B), Set.copyOf(this.queue.unknown(later)));
        this.queue.read(Set.of(A), later);
        this.queue.goOn(later);
        assertEquals(OptionalLong.empty(), this.queue.time(), "B has something left");
        assertEquals(OptionalLong.of(11_000), this.timeAt(later));
        assertEquals(OptionalLong.empty(), this.queue.time(), "it is told once");
        assertEquals(List.of(), this.queue.unknown(later + 999), "the brokers aren't asked all the time");
        for (int second = 1; second < 60; second++)
            assertEquals(OptionalLong.of(11_000 + second * 1_000), this.timeAt(later + second * 1_000));

        this.queue.read(Set.of(A, B), later + 60_000);
        this.queue.goOn(later + 60_000);
        add(this.queue, A, 20);
        assertEquals(OptionalLong.empty(), this.queue.time(), "a record came meanwhile");
    }

    /* What a producer kept meanwhile comes with the time when it was sent */
    @Test
    void itsTimeStopsWhileTheBrokersDontAnswer()
    {
        this.queue.withClock();
        add(this.queue, A, 10);
        this.queue.read(Set.of(B), NOW * 1000);
        assertEquals(List.of(10), given(this.queue));
        assertEquals(OptionalLong.of(11_000), this.timeAt((NOW + 600) * 1000));
        assertEquals(OptionalLong.of(12_000), this.timeAt((NOW + 601) * 1000));
        assertEquals(OptionalLong.of(14_000), this.timeAt((NOW + 1200) * 1000));
    }

    @Test
    void aTopicThatBroughtNothingHasNoTime()
    {
        this.queue.withClock();
        assertEquals(List.of(), this.queue.unknown((NOW + 60) * 1000));
    }

    /* Its stream is gone: the other topics would wait forever for it to go back */
    @Test
    void aTopicThatIsOverDoesntStartOver()
    {
        this.queue.startOver();
        assertTrue(this.queue.isStartingOver());
        this.queue.close();
        assertFalse(this.queue.isStartingOver());
        this.queue.startOver();
        assertFalse(this.queue.isStartingOver());
    }

    @Test
    void recordsOutOfOrderAfterAPause()
    {
        add(this.queue, A, 1, 200, 190);
        add(this.queue, B, 1, 80, 150, 210);
        assertEquals(List.of(1, 1, 80, 150, 200, 190), given(this.queue));
    }

    /**
     * Partitions out of order by up to {@code LATE}, with pauses. Whatever comes when, a record is never later than that,
     * after a more recent one that was given: a stream that accepts as much gets everything.
     */
    @Test
    void randomTopics()
    {
        for (int seed = 0; seed < 20_000; seed++)
        {
            var random = new Random(seed);
            var queue = queue(false, 0);
            var left = List.of(topic(random), topic(random));
            int all = left.getFirst().size() + left.getLast().size();
            var given = new ArrayList<Integer>();
            while (given.size() < all)
            {
                int one = random.nextInt(2);
                for (int i = random.nextInt(5); i > 0 && !left.get(one).isEmpty(); i--)
                    add(queue, one == 0 ? A : B, left.get(one).removeFirst());
                if (random.nextBoolean())
                    given.addAll(given(queue));
                /* The broker only says that a partition is read when it is */
                var read = queue.unknown(NOW * 1000).stream().filter(partition -> left.get(partition.partition()).isEmpty()).toList();
                if (!read.isEmpty())
                    queue.read(read, NOW * 1000);
                given.addAll(given(queue));
            }
            int latest = 0;
            for (int time : given)
            {
                assertTrue(time >= latest - LATE, "seed " + seed + ": " + time + " comes after " + latest + " in " + given);
                latest = Math.max(latest, time);
            }
        }
    }

    private static List<Integer> topic(Random random)
    {
        int time = 0;
        var arrivals = new TreeMap<Integer, List<Integer>>();
        for (int i = random.nextInt(20); i > 0; i--)
        {
            time += random.nextInt(8) == 0 ? random.nextInt(300) : random.nextInt(20);
            arrivals.computeIfAbsent(time + random.nextInt(LATE + 1), _ -> new ArrayList<>()).add(time);
        }
        return new ArrayList<>(arrivals.values().stream().flatMap(List::stream).toList());
    }

    /** Once the brokers have nothing left. */
    private OptionalLong timeAt(long now)
    {
        this.queue.read(Set.of(A, B), now);
        this.queue.goOn(now);
        return this.queue.time();
    }

    private static TopicQueue queue(boolean isUntilCaughtUp, long idleAfter)
    {
        var queue = new TopicQueue("topic", isUntilCaughtUp, KafkaProperties.of(Duration.ofSeconds(idleAfter)));
        queue.assign(List.of(A, B), NOW * 1000);
        return queue;
    }

    private static void add(TopicQueue queue, TopicPartition partition, int... times)
    {
        for (int time : times)
            queue.add(new ConsumerRecord<>(partition.topic(), partition.partition(), 0, time * 1000L, TimestampType.CREATE_TIME, 0, 0, new byte[0], new byte[0], new RecordHeaders(), Optional.empty()), NOW * 1000);
    }

    private static List<Integer> given(TopicQueue queue)
    {
        var given = new ArrayList<Integer>();
        for (var record = queue.next(); record.isPresent(); record = queue.next())
            given.add((int) (record.get().timestamp() / 1000));
        return given;
    }
}
