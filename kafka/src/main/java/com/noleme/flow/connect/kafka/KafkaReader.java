package com.noleme.flow.connect.kafka;

import com.noleme.flow.Endable;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    private final KafkaProperties properties;
    private final Optional<SharedTopics> shared;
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

    private static final Logger logger = LoggerFactory.getLogger(KafkaReader.class);

    /**
     * @param consumer a consumer of its own, with a group and without auto-commit. {@link FlowKafka#connect} makes one
     */
    public KafkaReader(Consumer<byte[], byte[]> consumer, KafkaProperties properties)
    {
        this(consumer, properties, Set.of());
    }

    /**
     * @param shared the topics it shares with the other instances of its group, as {@link FlowKafka#share} tells. Empty if it
     *               reads its topics whole
     */
    public KafkaReader(Consumer<byte[], byte[]> consumer, KafkaProperties properties, Set<String> shared)
    {
        this.consumer = consumer;
        this.properties = properties;
        this.shared = shared.isEmpty() ? Optional.empty() : Optional.of(new SharedTopics(Set.copyOf(shared), consumer, this));
        this.isDealt = shared.isEmpty();
        /* Their partitions come together, whichever is read first */
        shared.forEach(topic -> this.topics.put(topic, new TopicQueue(topic, false, properties)));
        this.ends = new EndOffsets(consumer, properties);
        this.commits = new Commits(consumer, this.shared.isPresent(), properties);
        this.thread = Thread.ofPlatform().daemon().name("kafka-reader").unstarted(this::run);
    }

    /**
     * Streams the records of a topic, endlessly, the oldest first across its partitions.
     */
    public Generator<ConsumerRecord<byte[], byte[]>> read(String topic)
    {
        return this.shared.isPresent() ? this.readShared(topic) : this.read(new TopicQueue(topic, false, this.properties));
    }

    /**
     * Same as {@link #read}, and stops once nothing is left to read for the time being. That isn't the end of the topic: what
     * waits for its next records is left to the next run, which reads it again.
     */
    public Generator<ConsumerRecord<byte[], byte[]>> readAvailable(String topic)
    {
        if (this.shared.isPresent())
            throw new IllegalStateException("the topic " + topic + " is shared: an instance that stops there gives its partitions back, which starts the others over");
        return this.read(new TopicQueue(topic, true, this.properties));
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

    /**
     * Of a stream of this reader. Any other stays as it is.
     */
    synchronized Generator<ConsumerRecord<byte[], byte[]>> withClock(Generator<ConsumerRecord<byte[], byte[]>> records)
    {
        switch (records)
        {
            case Reading reading -> reading.topic.withClock();
            case SharedReading(var reading) -> reading.topic.withClock();
            default -> {}
        }
        return records;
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
        long most = this.properties.drain().toMillis();
        synchronized (this) {
            this.isDealt = false;
            this.topics.values().forEach(TopicQueue::unassign);
            this.notifyAll();
            for (long left = most; isWaiting && left > 0 && !this.isClosing && this.isAnyStartingOver(); left = start + most - System.currentTimeMillis())
            {
                try {
                    this.wait(left);
                }
                catch (InterruptedException e) {
                    throw new InterruptException(e);
                }
            }
            if (isWaiting && !this.isClosing && this.isAnyStartingOver())
                logger.warn("What is in progress takes more than {} s: another instance handles it again", this.properties.drain().toSeconds());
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
            this.wait(this.properties.hold().toMillis());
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
            this.wait(this.properties.hold().toMillis());
            /* The first records of a partition may come along with it, before the streams went back */
            if (this.canGive())
                record = topic.next();
        }
        if (this.failure.isPresent())
            throw new IllegalStateException("the topics can't be read any more", this.failure.get());
        if (record.isEmpty())
        {
            if (topic.isOver())
                return Next.stop();
            var time = topic.time();
            return time.isPresent() ? Next.item(time(topic.name(), time.getAsLong())) : Next.skip();
        }

        var partition = new TopicPartition(record.get().topic(), record.get().partition());
        return Next.item(record.get()).onDone(this.commits.give(partition, record.get().offset()));
    }

    /** It is of no partition. */
    private static ConsumerRecord<byte[], byte[]> time(String topic, long time)
    {
        return new ConsumerRecord<>(topic, -1, -1, time, TimestampType.CREATE_TIME, 0, 0, null, null, new RecordHeaders(), Optional.empty());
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
                this.add(this.consumer.poll(this.pause() ? this.properties.pollWhenFull() : this.properties.poll()));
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
        this.nextListing = now + this.properties.betweenListings().toMillis();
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
                boolean isFull = !topic.isClosed() && topic.size(partition) >= this.properties.kept();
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
        this.nextQuestion = System.currentTimeMillis() + this.properties.betweenQuestions().toMillis();
        synchronized (this) {
            for (var topic : this.topics.values())
            {
                var ofTopic = read.stream().filter(partition -> partition.topic().equals(topic.name())).toList();
                if (ofTopic.isEmpty())
                    continue;
                topic.read(ofTopic, now);
                /* While a broker is down, what was sent meanwhile is still to come */
                if (ofTopic.stream().noneMatch(this.ends::isLost))
                    topic.goOn(now);
            }
            this.notifyAll();
        }
    }

    private synchronized List<TopicPartition> unknown(long now)
    {
        return this.topics.values().stream().flatMap(topic -> topic.unknown(now).stream()).toList();
    }

    private static final class Reading implements Generator<ConsumerRecord<byte[], byte[]>>, Endable, AutoCloseable
    {
        private final KafkaReader reader;
        private final TopicQueue topic;
        private boolean isEnding;

        private Reading(KafkaReader reader, TopicQueue topic)
        {
            this.reader = reader;
            this.topic = topic;
        }

        /** What waits here isn't done: the next run reads it. */
        @Override
        public void end()
        {
            this.isEnding = true;
        }

        @Override
        public Next<ConsumerRecord<byte[], byte[]>> next() throws InterruptedException
        {
            return this.isEnding ? Next.stop() : this.reader.next(this.topic);
        }

        @Override
        public void close()
        {
            this.reader.close(this.topic);
        }
    }

    private record SharedReading(Reading reading) implements Generator<ConsumerRecord<byte[], byte[]>>, Rewindable, Endable, AutoCloseable
    {
        @Override
        public void end()
        {
            this.reading.end();
        }

        @Override
        public Next<ConsumerRecord<byte[], byte[]>> next() throws InterruptedException
        {
            return this.reading.next();
        }

        @Override
        public void rewind()
        {
            this.reading.reader.rewind(this.reading.topic);
        }

        @Override
        public void close()
        {
            this.reading.close();
        }
    }
}
