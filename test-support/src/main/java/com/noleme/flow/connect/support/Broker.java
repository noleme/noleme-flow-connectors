package com.noleme.flow.connect.support;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.consumer.OffsetCommitCallback;
import org.apache.kafka.clients.consumer.RetriableCommitFailedException;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * Kafka topics in memory, read through the client's own {@link MockConsumer}. It outlives the consumers: what they
 * commit is where the next ones start. A record may wait for a condition before it can be polled, which scripts how
 * topics interleave.
 */
public final class Broker
{
    private final Map<String, List<Partition>> topics = new ConcurrentHashMap<>();
    private final List<BrokerConsumer> consumers = new CopyOnWriteArrayList<>();
    private volatile Optional<RuntimeException> outage = Optional.empty();
    private final AtomicInteger refusedCommits = new AtomicInteger();
    private volatile Exception refusal;
    private final List<Set<TopicPartition>> commits = new CopyOnWriteArrayList<>();
    private final Group group = new Group();

    private volatile boolean isReadFromTheEnd;
    private volatile Duration waited = Duration.ZERO;

    private record Entry(Optional<String> key, String text, long timestamp, BooleanSupplier ready) {}

    private static final class Partition
    {
        final List<Entry> entries = new CopyOnWriteArrayList<>();
        final List<Long> delivered = new CopyOnWriteArrayList<>();
        volatile long committed;
        volatile boolean isLost;
        volatile boolean isCommittedLately;
    }

    public Broker topic(String name, int partitions)
    {
        this.topics.put(name, IntStream.range(0, partitions).mapToObj(_ -> new Partition()).toList());
        return this;
    }

    public void addPartition(String topic)
    {
        this.topics.compute(topic, (_, partitions) -> Stream.concat(partitions.stream(), Stream.of(new Partition())).toList());
    }

    public void send(String topic, int partition, String text)
    {
        this.sendWhen(() -> true, topic, partition, text);
    }

    /**
     * Sends a record that polls leave out, along with those after it in its partition, until {@code ready} holds.
     */
    public void sendWhen(BooleanSupplier ready, String topic, int partition, String text)
    {
        this.add(topic, partition, new Entry(Optional.empty(), text, ConsumerRecord.NO_TIMESTAMP, ready));
    }

    public void send(String topic, int partition, Instant at, String text)
    {
        this.sendWhen(() -> true, topic, partition, at, text);
    }

    public void sendWhen(BooleanSupplier ready, String topic, int partition, Instant at, String text)
    {
        this.add(topic, partition, new Entry(Optional.empty(), text, at.toEpochMilli(), ready));
    }

    public void sendWithKey(String topic, int partition, Instant at, String key, String text)
    {
        this.add(topic, partition, new Entry(Optional.of(key), text, at.toEpochMilli(), () -> true));
    }

    /**
     * Makes every poll fail from now on.
     */
    public void fail(RuntimeException outage)
    {
        this.outage = Optional.of(outage);
    }

    /**
     * Makes the next commits fail, as while the brokers choose another coordinator.
     */
    public void refuseCommits(int commits)
    {
        this.refuseCommits(commits, new RetriableCommitFailedException("made up"));
    }

    public void refuseCommits(int commits, Exception refusal)
    {
        this.refusal = refusal;
        this.refusedCommits.set(commits);
    }

    /**
     * Makes consumers start with what comes next, where nothing was committed.
     */
    public void readFromTheEnd()
    {
        this.isReadFromTheEnd = true;
    }

    /**
     * Lets a week go by for the brokers: they forget what was committed before the last call.
     */
    public void letAWeekGoBy()
    {
        for (var topic : this.topics.values())
        {
            for (var partition : topic)
            {
                if (!partition.isCommittedLately)
                    partition.committed = 0;
                partition.isCommittedLately = false;
            }
        }
    }

    /**
     * A partition whose broker doesn't answer, until it's found again.
     */
    public void lose(String topic, int partition, boolean isLost)
    {
        this.topics.get(topic).get(partition).isLost = isLost;
    }

    /**
     * @return the partitions of each commit
     */
    public List<Set<TopicPartition>> commits()
    {
        return List.copyOf(this.commits);
    }

    public long committed(String topic, int partition)
    {
        return this.topics.get(topic).get(partition).committed;
    }

    /**
     * @return whether a record of the partition with that text was committed
     */
    public boolean isCommitted(String topic, int partition, String text)
    {
        var read = this.topics.get(topic).get(partition);
        return read.entries.stream().limit(read.committed).anyMatch(entry -> entry.text().equals(text));
    }

    /**
     * @return whether every record of the topic was committed
     */
    public boolean isDone(String topic)
    {
        return this.topics.get(topic).stream().allMatch(partition -> partition.committed == partition.entries.size());
    }

    /**
     * @return the offsets polled so far, in order, those polled again included
     */
    public List<Long> delivered(String topic, int partition)
    {
        return List.copyOf(this.topics.get(topic).get(partition).delivered);
    }

    /**
     * @return how many of the topic's records were polled, those polled again included
     */
    public long delivered(String topic)
    {
        return this.topics.get(topic).stream().mapToLong(partition -> partition.delivered.size()).sum();
    }

    /**
     * @return how many of the topic's records were committed
     */
    public long committed(String topic)
    {
        return this.topics.get(topic).stream().mapToLong(partition -> partition.committed).sum();
    }

    /**
     * Deals the partitions of shared topics one by one, as another assignor would, and not by number.
     */
    public void dealOneByOne()
    {
        this.group.isOneByOne = true;
    }

    /**
     * Makes shared topics wait for that long before their partitions are dealt, as for an instance that has a lot in progress.
     */
    public void dealAfter(Duration wait)
    {
        this.group.wait = wait;
    }

    /**
     * Makes the group go on without its instances, as when they don't poll for too long, or can't reach the brokers. They join it
     * again as soon as they can.
     */
    public void expel()
    {
        this.group.expel();
    }

    /**
     * @return whether that many instances share the topics, and each has its partitions
     */
    public boolean isDealt(int instances)
    {
        var members = this.consumers.stream().filter(this.group::isMember).toList();
        return members.size() == instances && members.stream().allMatch(consumer -> consumer.dealt == this.group.generation());
    }

    /**
     * @return for how long a consumer was last ready to wait for a partition that is lost. It's told at once here
     */
    public Duration waited()
    {
        return this.waited;
    }

    /**
     * A consumer of its own for each reader, as the real client would make.
     */
    public Consumer<byte[], byte[]> consumer()
    {
        var consumer = new BrokerConsumer();
        this.consumers.add(consumer);
        return consumer;
    }

    public int connections()
    {
        return this.consumers.size();
    }

    public int openConnections()
    {
        return (int) this.consumers.stream().filter(consumer -> !consumer.closed()).count();
    }

    private void add(String topic, int partition, Entry entry)
    {
        this.topics.get(topic).get(partition).entries.add(entry);
    }

    /**
     * The instances that share topics. Each time one comes or goes, all of them give their partitions back, then get others.
     */
    private final class Group
    {
        final List<BrokerConsumer> members = new ArrayList<>();
        int generation;
        long changedAt;
        volatile int expelledAt = -1;
        volatile boolean isOneByOne;
        volatile Duration wait = Duration.ZERO;

        synchronized void join(BrokerConsumer member)
        {
            this.members.add(member);
            this.change();
        }

        synchronized void expel()
        {
            this.change();
            this.expelledAt = this.generation;
        }

        private void change()
        {
            this.generation++;
            this.changedAt = System.nanoTime();
        }

        synchronized void leave(BrokerConsumer member)
        {
            if (this.members.remove(member))
                this.change();
        }

        synchronized boolean isMember(BrokerConsumer member)
        {
            return this.members.contains(member);
        }

        synchronized int generation()
        {
            return this.generation;
        }

        /**
         * @return the member's partitions, once all of them gave theirs back
         */
        synchronized Optional<List<TopicPartition>> deal(BrokerConsumer member)
        {
            if (System.nanoTime() - this.changedAt < this.wait.toNanos() || this.members.stream().anyMatch(one -> one.joined != this.generation))
                return Optional.empty();
            int index = this.members.indexOf(member);
            var all = member.subscription().stream().sorted().flatMap(topic -> member.partitionsFor(topic).stream()).toList();
            return Optional.of(IntStream.range(0, all.size())
                .filter(i -> (this.isOneByOne ? i : all.get(i).partition()) % this.members.size() == index)
                .mapToObj(i -> new TopicPartition(all.get(i).topic(), all.get(i).partition()))
                .toList()
            );
        }
    }

    private final class BrokerConsumer extends MockConsumer<byte[], byte[]>
    {
        private static final int MAX_POLL_RECORDS = 5;
        /* By partition, the next offset to read */
        private final Map<TopicPartition, Long> next = new ConcurrentHashMap<>();
        /* Those whose position it asked for */
        private final Set<TopicPartition> known = ConcurrentHashMap.newKeySet();
        /* In a group: the last generation it gave its partitions back for, and the one it has some of */
        private volatile int joined;
        private volatile int dealt;
        private volatile boolean isExpelled;

        BrokerConsumer()
        {
            super("earliest");
        }

        @Override
        public synchronized List<PartitionInfo> partitionsFor(String topic)
        {
            return IntStream.range(0, Broker.this.topics.get(topic).size())
                .mapToObj(partition -> new PartitionInfo(topic, partition, null, null, null))
                .toList()
            ;
        }

        @Override
        public synchronized void assign(Collection<TopicPartition> partitions)
        {
            super.assign(partitions);
            this.start(partitions);
        }

        @Override
        public void subscribe(Collection<String> topics)
        {
            this.subscribe(topics, new ConsumerRebalanceListener()
            {
                @Override
                public void onPartitionsRevoked(Collection<TopicPartition> partitions) {}

                @Override
                public void onPartitionsAssigned(Collection<TopicPartition> partitions) {}
            });
        }

        @Override
        public void subscribe(Collection<String> topics, ConsumerRebalanceListener listener)
        {
            super.subscribe(topics, new ConsumerRebalanceListener()
            {
                @Override
                public void onPartitionsRevoked(Collection<TopicPartition> partitions)
                {
                    if (BrokerConsumer.this.isExpelled)
                        listener.onPartitionsLost(partitions);
                    else
                        listener.onPartitionsRevoked(partitions);
                }

                /* The real client says nothing before the group has dealt */
                @Override
                public void onPartitionsAssigned(Collection<TopicPartition> partitions)
                {
                    if (BrokerConsumer.this.dealt == BrokerConsumer.this.joined)
                        listener.onPartitionsAssigned(partitions);
                }
            });
            Broker.this.group.join(this);
        }

        private void follow()
        {
            for (int generation = Broker.this.group.generation(); this.joined != generation; generation = Broker.this.group.generation())
            {
                this.dealt = -1;
                this.isExpelled = generation == Broker.this.group.expelledAt;
                super.rebalance(List.of());
                this.next.clear();
                this.joined = generation;
            }
            if (this.dealt == this.joined)
                return;
            Broker.this.group.deal(this).ifPresent(partitions -> {
                this.dealt = this.joined;
                super.rebalance(partitions);
                this.start(partitions);
            });
        }

        private void start(Collection<TopicPartition> partitions)
        {
            for (TopicPartition partition : partitions)
            {
                /* The others stay where they are */
                if (this.next.containsKey(partition))
                    continue;
                var read = this.partition(partition);
                long start = Broker.this.isReadFromTheEnd && read.committed == 0 ? read.entries.size() : read.committed;
                this.next.put(partition, start);
                super.updateBeginningOffsets(Map.of(partition, 0L));
                super.commitAsync(Map.of(partition, new OffsetAndMetadata(start)), null);
            }
        }

        @Override
        public synchronized void seekToBeginning(Collection<TopicPartition> partitions)
        {
            super.seekToBeginning(partitions);
            partitions.forEach(partition -> this.next.put(partition, 0L));
        }

        @Override
        public synchronized ConsumerRecords<byte[], byte[]> poll(Duration timeout)
        {
            if (Broker.this.outage.isPresent())
                throw Broker.this.outage.get();
            if (Broker.this.group.isMember(this))
                this.follow();

            this.known.addAll(this.assignment());
            int polled = 0;
            for (TopicPartition partition : this.assignment())
            {
                if (this.paused().contains(partition) || this.partition(partition).isLost)
                    continue;
                for (long offset = this.next.get(partition); polled < MAX_POLL_RECORDS && this.isReady(partition, offset); offset++)
                {
                    this.addRecord(record(partition, offset, this.partition(partition).entries.get((int) offset)));
                    this.partition(partition).delivered.add(offset);
                    this.next.put(partition, offset + 1);
                    polled++;
                }
            }
            /* As the real client does, for less long */
            if (polled == 0)
                pause();
            return super.poll(timeout);
        }

        @Override
        public synchronized void commitAsync(Map<TopicPartition, OffsetAndMetadata> offsets, OffsetCommitCallback callback)
        {
            if (Broker.this.refusedCommits.getAndUpdate(left -> Math.max(0, left - 1)) > 0)
            {
                callback.onComplete(offsets, Broker.this.refusal);
                return;
            }
            this.keep(offsets);
            callback.onComplete(offsets, null);
        }

        @Override
        public synchronized void commitSync(Map<TopicPartition, OffsetAndMetadata> offsets, Duration timeout)
        {
            refuseIfInterrupted();
            if (Broker.this.refusedCommits.getAndUpdate(left -> Math.max(0, left - 1)) > 0 && Broker.this.refusal instanceof RuntimeException refusal)
                throw refusal;
            this.keep(offsets);
        }

        private void keep(Map<TopicPartition, OffsetAndMetadata> offsets)
        {
            Broker.this.commits.add(offsets.keySet());
            offsets.forEach((partition, offset) -> {
                this.partition(partition).committed = offset.offset();
                this.partition(partition).isCommittedLately = true;
            });
        }

        @Override
        public synchronized void close()
        {
            refuseIfInterrupted();
            Broker.this.group.leave(this);
            super.close();
        }

        /* A record that isn't ready isn't there */
        @Override
        public synchronized Map<TopicPartition, Long> endOffsets(Collection<TopicPartition> partitions, Duration timeout)
        {
            if (partitions.stream().anyMatch(partition -> this.partition(partition).isLost))
                throw new TimeoutException("made up");
            return partitions.stream().collect(Collectors.toMap(partition -> partition, partition ->
                LongStream.iterate(this.next.get(partition), offset -> this.isReady(partition, offset), offset -> offset + 1).reduce(this.next.get(partition), (_, offset) -> offset + 1)
            ));
        }

        @Override
        public synchronized long position(TopicPartition partition, Duration timeout)
        {
            if (this.partition(partition).isLost)
            {
                Broker.this.waited = timeout;
                throw new TimeoutException("made up");
            }
            /* The real client asks for all of them at once, in a poll or here, and that takes a while */
            if (!timeout.isZero())
                this.known.addAll(this.assignment());
            if (!this.known.contains(partition))
                throw new TimeoutException("not known yet");
            return this.next.get(partition);
        }

        private boolean isReady(TopicPartition partition, long offset)
        {
            var entries = this.partition(partition).entries;
            return offset < entries.size() && entries.get((int) offset).ready().getAsBoolean();
        }

        private static ConsumerRecord<byte[], byte[]> record(TopicPartition partition, long offset, Entry entry)
        {
            var value = entry.text().getBytes(StandardCharsets.UTF_8);
            return new ConsumerRecord<>(partition.topic(), partition.partition(), offset, entry.timestamp(), TimestampType.CREATE_TIME, 0, value.length, entry.key().map(key -> key.getBytes(StandardCharsets.UTF_8)).orElse(null), value, new RecordHeaders(), Optional.empty());
        }

        private Partition partition(TopicPartition partition)
        {
            return Broker.this.topics.get(partition.topic()).get(partition.partition());
        }

        private static void pause()
        {
            try {
                Thread.sleep(1);
            }
            catch (InterruptedException e) {
                throw new InterruptException(e);
            }
        }

        /* The real client neither commits nor closes cleanly on an interrupted thread */
        private static void refuseIfInterrupted()
        {
            if (Thread.interrupted())
                throw new InterruptException("interrupted");
        }
    }
}
