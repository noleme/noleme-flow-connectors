package com.noleme.flow.connect.kafka;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.InterruptException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads the topics of a run, all of them with one consumer, and commits each record once its item is done, whatever the
 * {@code maxParallelism}: a record that wasn't handled when a run ends is read again by the next one.
 * <p>
 * The consumer polls on a thread of its own: a flow that takes its time doesn't keep it from answering the brokers, and a
 * broker that does doesn't keep the flow from what already came. Everything that is done is committed at once, for all of
 * the topics, so that none of them restarts from further than another.
 * <p>
 * It takes every partition of its topics ({@code assign}, not {@code subscribe}), so nothing moves between consumers during
 * a run. Those that a topic gets during the run are read too.
 * <p>
 * Or it shares its topics with the other instances of its group. Each time one comes or goes, its streams start over: what is
 * in progress ends, what is done is committed, and the rest is read again, here or by the instance that has the partition then.
 */
public final class KafkaReader implements AutoCloseable
{
    private final Consumer<byte[], byte[]> consumer;
    private final Duration idleAfter;
    private final Optional<SharedTopics> shared;
    /* Past that many records in memory, a partition isn't read until some of them are given */
    private final int enough;
    private final Thread thread;

    /* What the thread that polls shares with those of the flow, under the lock of this object */
    private final Map<String, TopicQueue> topics = new HashMap<>();
    private final Set<String> isRead = new HashSet<>();
    private Optional<Throwable> failure = Optional.empty();
    private boolean isClosing;
    /* Whether it has the partitions that its group gives it, which can be none. Always so if its topics aren't shared */
    private boolean isDealt;

    /* What only the thread that polls uses, and the one that closes after it */
    private final EndOffsets ends;
    private final Commits commits;
    private final Set<TopicPartition> assigned = new HashSet<>();
    private long nextQuestion;
    private long nextListing;

    /* How long a topic that has nothing holds a call. On the pipeline runtime, the other streams wait meanwhile */
    private static final long WAIT = Duration.ofMillis(20).toMillis();
    /* A partition that has room again, or a silence that is long enough, waits for the end of a poll */
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(20);
    /* The flow empties a full partition in less than that: it would wait for the end of a longer poll, which brings nothing */
    private static final Duration FULL_POLL_TIMEOUT = Duration.ofMillis(1);
    private static final long ASK_EVERY = Duration.ofMillis(20).toMillis();
    /* The consumer knows them: it asks the brokers every metadata.max.age.ms */
    private static final long LIST_PARTITIONS_EVERY = Duration.ofSeconds(1).toMillis();
    /* How long a group waits for what is in progress here. Past max.poll.interval.ms, 5 minutes by default, it goes on without */
    private static final Duration DRAIN_AT_MOST = Duration.ofMinutes(2);
    static final int ENOUGH = 1000;
    private static final Logger logger = LoggerFactory.getLogger(KafkaReader.class);

    /**
     * @param consumer a consumer of its own, with a group and without auto-commit. {@link FlowKafka#connect} makes one
     * @param idleAfter how long a partition may have nothing new before the others of its topic go on without it
     */
    public KafkaReader(Consumer<byte[], byte[]> consumer, Duration idleAfter)
    {
        this(consumer, idleAfter, Set.of());
    }

    /**
     * @param shared the topics it shares with the other instances of its group, as {@link FlowKafka#share} tells. Empty if it
     *               reads its topics whole
     */
    public KafkaReader(Consumer<byte[], byte[]> consumer, Duration idleAfter, Set<String> shared)
    {
        this(consumer, idleAfter, shared, ENOUGH);
    }

    KafkaReader(Consumer<byte[], byte[]> consumer, Duration idleAfter, Set<String> shared, int enough)
    {
        this.consumer = consumer;
        this.idleAfter = idleAfter;
        this.enough = enough;
        this.shared = shared.isEmpty() ? Optional.empty() : Optional.of(new SharedTopics(Set.copyOf(shared), consumer, this));
        this.isDealt = shared.isEmpty();
        /* Their partitions come together, whichever is read first */
        shared.forEach(topic -> this.topics.put(topic, new TopicQueue(topic, false, idleAfter)));
        this.ends = new EndOffsets(consumer);
        this.commits = new Commits(consumer, this.shared.isPresent());
        this.thread = Thread.ofPlatform().daemon().name("kafka-reader").unstarted(this::run);
    }

    /**
     * Streams the records of a topic, endlessly, the oldest first across its partitions.
     */
    public Generator<ConsumerRecord<byte[], byte[]>> read(String topic)
    {
        return this.shared.isPresent() ? this.readShared(topic) : this.read(new TopicQueue(topic, false, this.idleAfter));
    }

    /**
     * Same as {@link #read}, and stops once nothing is left to read for the time being. That isn't the end of the topic: what
     * waits for its next records is left to the next run, which reads it again.
     */
    public Generator<ConsumerRecord<byte[], byte[]>> readAvailable(String topic)
    {
        if (this.shared.isPresent())
            throw new IllegalStateException("the topic " + topic + " is shared: an instance that stops there gives its partitions back, which starts the others over");
        return this.read(new TopicQueue(topic, true, this.idleAfter));
    }

    private synchronized Generator<ConsumerRecord<byte[], byte[]>> read(TopicQueue topic)
    {
        if (this.topics.putIfAbsent(topic.name(), topic) != null)
            throw alreadyRead(topic.name());
        this.start();
        return new Reading(this, topic);
    }

    private synchronized Generator<ConsumerRecord<byte[], byte[]>> readShared(String name)
    {
        var topic = this.topics.get(name);
        if (topic == null)
            throw new IllegalStateException("the topic " + name + " isn't among those that this reader shares: " + this.topics.keySet());
        if (!this.isRead.add(name))
            throw alreadyRead(name);
        this.start();
        return new SharedReading(new Reading(this, topic));
    }

    private static IllegalStateException alreadyRead(String topic)
    {
        return new IllegalStateException("the topic " + topic + " is already read by another stream of this run: both would commit the same records");
    }

    private void start()
    {
        if (this.thread.getState() == Thread.State.NEW)
            this.thread.start();
    }

    /**
     * The runtime calls this after the last {@code onDone}: what is done by then is committed.
     */
    @Override
    public void close() throws InterruptedException
    {
        synchronized (this) {
            this.isClosing = true;
            this.notifyAll();
        }
        this.thread.join();
        try (this.consumer) {
            this.commits.commitLast();
        }
    }

    /**
     * The group takes every partition back. What is in progress ends first, so that what is done is committed.
     *
     * @param isWaiting whether the group waits meanwhile. It has already gone on otherwise
     */
    void takeBack(boolean isWaiting)
    {
        long start = System.currentTimeMillis();
        synchronized (this) {
            this.isDealt = false;
            this.topics.values().forEach(TopicQueue::unassign);
            this.notifyAll();
            for (long left = DRAIN_AT_MOST.toMillis(); isWaiting && left > 0 && !this.isClosing && this.isAnyStartingOver(); left = start + DRAIN_AT_MOST.toMillis() - System.currentTimeMillis())
            {
                try {
                    this.wait(left);
                }
                catch (InterruptedException e) {
                    throw new InterruptException(e);
                }
            }
            if (isWaiting && !this.isClosing && this.isAnyStartingOver())
                logger.warn("What is in progress takes more than {} s: another instance handles it again", DRAIN_AT_MOST.toSeconds());
        }
        if (isWaiting)
            this.commits.commitLast();
        this.commits.forget();
        logger.info("{} partitions were taken back, {} ms after the group asked for them", this.assigned.size(), System.currentTimeMillis() - start);
        this.assigned.clear();
        this.ends.forget();
    }

    /**
     * The group gives partitions.
     */
    void take(Collection<TopicPartition> partitions)
    {
        this.assigned.addAll(partitions);
        synchronized (this) {
            /* Even if nothing came of them: they may be idle by then, and wouldn't wait for each other */
            this.isRead.forEach(topic -> this.topics.get(topic).startOver());
            this.topics.values().forEach(topic -> topic.assign(partitions.stream().filter(partition -> partition.topic().equals(topic.name())).toList(), System.currentTimeMillis()));
            this.isDealt = true;
            this.notifyAll();
        }
    }

    private boolean isAnyStartingOver()
    {
        return this.topics.values().stream().anyMatch(TopicQueue::isStartingOver);
    }

    private synchronized void rewind(TopicQueue topic)
    {
        if (!topic.isStartingOver() && topic.hasGiven())
            throw new IllegalStateException("the stream of " + topic.name() + " starts over because of one that this reader doesn't have: topics that are joined are shared together, by one reader");
        topic.startedOver();
        this.notifyAll();
    }

    private synchronized Next<ConsumerRecord<byte[], byte[]>> next(TopicQueue topic) throws InterruptedException
    {
        if (topic.isStartingOver())
            return Next.restart();
        if (!this.canGive() && this.failure.isEmpty())
        {
            this.wait(WAIT);
            /* The group may take minutes. A stream that skips meanwhile would become idle, and those joined with it go on without */
            if (!this.canGive() && this.failure.isEmpty())
            {
                topic.startOver();
                return Next.restart();
            }
        }
        var record = topic.next();
        if (record.isEmpty() && !topic.isOver() && this.failure.isEmpty())
        {
            this.wait(WAIT);
            /* The first records of a partition may come along with it, before the streams went back */
            if (this.canGive())
                record = topic.next();
        }
        if (this.failure.isPresent())
            throw new IllegalStateException("the topics can't be read any more", this.failure.get());
        if (record.isEmpty())
            return topic.isOver() ? Next.stop() : Next.skip();

        var partition = new TopicPartition(record.get().topic(), record.get().partition());
        return Next.item(record.get()).onDone(this.commits.give(partition, record.get().offset()));
    }

    /* A record given before each topic went back would be of streams that are about to start over */
    private boolean canGive()
    {
        return this.isDealt && !this.isAnyStartingOver();
    }

    private synchronized void close(TopicQueue topic)
    {
        topic.close();
        this.notifyAll();
    }

    private synchronized boolean isClosing()
    {
        return this.isClosing;
    }

    private void run()
    {
        try {
            while (!this.isClosing())
            {
                this.assign();
                this.add(this.consumer.poll(this.pause() ? FULL_POLL_TIMEOUT : POLL_TIMEOUT));
                this.ask();
                /* The brokers remember those of shared topics for as long as the group has an instance */
                if (this.shared.isEmpty())
                    this.commits.start(this.assigned);
                this.commits.commit(System.currentTimeMillis());
            }
            /* A stream may have started during the last poll: its topic is in the last commit too */
            if (this.shared.isEmpty())
            {
                this.assign();
                this.commits.startLast(this.assigned);
            }
        }
        /* The flow's threads tell it */
        catch (RuntimeException | Error e) {
            synchronized (this) {
                this.failure = Optional.of(e);
                this.notifyAll();
            }
        }
    }

    /**
     * Takes the partitions of the topics that were just asked for, and those that a topic got since.
     */
    private void assign()
    {
        if (this.shared.isPresent())
        {
            this.shared.get().subscribe();
            return;
        }
        long now = System.currentTimeMillis();
        var isAssigned = this.topicsByAssigned();
        for (var topic : isAssigned.get(false))
        {
            var partitions = this.partitionsOf(topic);
            if (partitions.isEmpty())
                throw new IllegalStateException("the topic " + topic.name() + " has no partition: does it exist?");
            this.assign(topic, partitions);
        }

        if (now < this.nextListing)
            return;
        this.nextListing = now + LIST_PARTITIONS_EVERY;
        for (var topic : isAssigned.get(true))
        {
            var partitions = this.partitionsOf(topic).stream().filter(partition -> !this.assigned.contains(partition)).toList();
            if (partitions.isEmpty())
                continue;
            logger.info("{} has more partitions, which are read from their start: {}", topic.name(), partitions);
            this.assign(topic, partitions);
            /* All of it is new, even for a group that only starts with what comes next */
            this.consumer.seekToBeginning(partitions);
        }
    }

    private List<TopicPartition> partitionsOf(TopicQueue topic)
    {
        return this.consumer.partitionsFor(topic.name()).stream().map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
    }

    private void assign(TopicQueue topic, List<TopicPartition> partitions)
    {
        this.assigned.addAll(partitions);
        synchronized (this) {
            topic.assign(partitions, System.currentTimeMillis());
        }
        this.consumer.assign(this.assigned);
    }

    /**
     * Leaves the partitions that have enough in memory, and those of the topics that are over.
     *
     * @return whether one of them will have room again
     */
    private boolean pause()
    {
        var left = new ArrayList<TopicPartition>();
        boolean isAnyFull = false;
        synchronized (this) {
            for (var partition : this.assigned)
            {
                var topic = this.topics.get(partition.topic());
                boolean isFull = !topic.isClosed() && topic.size(partition) >= this.enough;
                isAnyFull |= isFull;
                if (isFull || topic.isClosed())
                    left.add(partition);
            }
        }
        this.consumer.resume(this.assigned);
        this.consumer.pause(left);
        return isAnyFull;
    }

    private void add(ConsumerRecords<byte[], byte[]> records)
    {
        if (records.isEmpty())
            return;
        for (var partition : records.partitions())
        {
            this.ends.found(partition);
            this.commits.startAt(partition, records.records(partition).getFirst().offset());
        }
        long now = System.currentTimeMillis();
        synchronized (this) {
            records.forEach(record -> this.topics.get(record.topic()).add(record, now));
            this.notifyAll();
        }
    }

    /** Whether they have their partitions yet. */
    private synchronized Map<Boolean, List<TopicQueue>> topicsByAssigned()
    {
        return this.topics.values().stream().collect(Collectors.partitioningBy(topic -> this.assigned.stream().anyMatch(partition -> partition.topic().equals(topic.name()))));
    }

    /**
     * Asks whether the partitions that hold their topic back have anything left. What they had was polled just before.
     */
    private void ask()
    {
        long now = System.currentTimeMillis();
        if (now < this.nextQuestion)
            return;
        var unknown = this.unknown(now);
        if (unknown.isEmpty())
            return;

        var read = this.ends.read(unknown, now);
        this.nextQuestion = System.currentTimeMillis() + ASK_EVERY;
        synchronized (this) {
            for (var topic : this.topics.values())
            {
                var ofTopic = read.stream().filter(partition -> partition.topic().equals(topic.name())).toList();
                if (!ofTopic.isEmpty())
                    topic.read(ofTopic, now);
            }
            this.notifyAll();
        }
    }

    private synchronized List<TopicPartition> unknown(long now)
    {
        return this.topics.values().stream().flatMap(topic -> topic.unknown(now).stream()).toList();
    }

    private record Reading(KafkaReader reader, TopicQueue topic) implements Generator<ConsumerRecord<byte[], byte[]>>, AutoCloseable
    {
        @Override
        public Next<ConsumerRecord<byte[], byte[]>> next() throws InterruptedException
        {
            return this.reader.next(this.topic);
        }

        @Override
        public void close()
        {
            this.reader.close(this.topic);
        }
    }

    private record SharedReading(Reading reading) implements Generator<ConsumerRecord<byte[], byte[]>>, Rewindable, AutoCloseable
    {
        @Override
        public Next<ConsumerRecord<byte[], byte[]>> next() throws InterruptedException
        {
            return this.reading.next();
        }

        @Override
        public void rewind()
        {
            this.reading.reader().rewind(this.reading.topic());
        }

        @Override
        public void close()
        {
            this.reading.close();
        }
    }
}
