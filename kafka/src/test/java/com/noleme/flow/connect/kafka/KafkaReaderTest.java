package com.noleme.flow.connect.kafka;

import com.noleme.flow.Flow;
import com.noleme.flow.Window;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.node.Node;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KafkaReaderTest
{
    private final Broker broker = new Broker().topic("a", 2).topic("b", 1);
    private final List<String> written = new CopyOnWriteArrayList<>();

    @ParameterizedTest @EnumSource
    void oneConsumerAndOneCommitForAllTopics(Runner runner) throws Exception
    {
        this.broker.send("a", 0, "a0");
        this.broker.send("a", 1, "a1");
        this.broker.send("b", 0, "b0");
        var kafka = Flow.open(this.connect());
        runner.run(
            kafka.stream(FlowKafka.readAvailable("a")).sink(this::write),
            kafka.stream(FlowKafka.readAvailable("b")).sink(this::write)
        );

        assertEquals(Set.of("a0", "a1", "b0"), Set.copyOf(this.written));
        assertEquals(1, this.broker.connections());
        assertEquals(0, this.broker.openConnections());
        assertTrue(this.broker.isDone("a") && this.broker.isDone("b"));
        assertEquals(Set.of("a", "b"), this.broker.commits().getLast().stream().map(partition -> partition.topic()).collect(Collectors.toSet()));
    }

    /* The records of partition 1 only arrive once the reader has seen it silent for a while */
    @ParameterizedTest @EnumSource
    void aSilentPartitionIsWaitedFor(Runner runner) throws Exception
    {
        long start = System.nanoTime();
        this.broker.send("a", 0, Instant.ofEpochSecond(2), "second");
        this.broker.sendWhen(() -> System.nanoTime() - start > Duration.ofMillis(150).toNanos(), "a", 1, Instant.ofEpochSecond(1), "first");
        this.runUntil(runner, () -> this.broker.isDone("a"), Flow.open(this.connect(Duration.ofMillis(600))).stream(FlowKafka.read("a")).sink(this::write));

        assertEquals(List.of("first", "second"), this.written);
    }

    /* What it holds by then comes too */
    @ParameterizedTest @EnumSource
    void aPartitionIsAddedToATopic(Runner runner) throws Exception
    {
        this.broker.send("b", 0, "before");
        var isAdded = new AtomicBoolean();
        this.runUntil(runner, () -> {
            if (!this.written.isEmpty() && !isAdded.getAndSet(true))
            {
                this.broker.addPartition("b");
                this.broker.send("b", 1, "after");
                this.broker.send("b", 1, "later");
            }
            return this.broker.isDone("b") && this.written.size() == 3;
        }, Flow.open(this.connect()).stream(FlowKafka.read("b")).sink(this::write));

        assertEquals(List.of("before", "after", "later"), this.written);
    }

    @ParameterizedTest @EnumSource
    void aCommitThatFailsIsSentAgain(Runner runner) throws Exception
    {
        this.broker.refuseCommits(3);
        this.broker.send("a", 0, "a0");
        this.broker.send("a", 1, "a1");
        this.runUntil(runner, () -> this.broker.isDone("a"), Flow.open(this.connect()).stream(FlowKafka.read("a")).sink(this::write));

        assertEquals(2, this.written.size());
    }

    /* Topic b goes on, and what a's other partition has waits: the one that is lost may have something older */
    @ParameterizedTest @EnumSource
    void aPartitionThatDoesntAnswerOnlyHoldsItsTopic(Runner runner) throws Exception
    {
        this.broker.lose("a", 1, true);
        this.broker.send("a", 0, Instant.ofEpochSecond(2), "a-second");
        this.broker.send("a", 1, Instant.ofEpochSecond(1), "a-first");
        for (int i = 0; i < 20; i++)
            this.broker.send("b", 0, "b");
        var kafka = Flow.open(this.connect());
        /* Related, or the pipeline runtime would only run the first one */
        var b = kafka.stream(FlowKafka.read("b")).pipe(record -> {
            this.write(record);
            return record;
        });
        this.runUntil(runner, () -> {
            if (this.written.size() == 20)
                this.broker.lose("a", 1, false);
            return this.broker.isDone("a");
        }, kafka.stream(FlowKafka.read("a")).join(Window.soFar(b), (a, _) -> a).sink(this::write));

        assertEquals(Set.of("b"), Set.copyOf(this.written.subList(0, 20)));

        assertEquals(List.of("a-first", "a-second"), this.written.stream().filter(text -> text.startsWith("a")).toList());
    }

    @ParameterizedTest @EnumSource
    void anOutageFailsTheRun(Runner runner)
    {
        this.broker.fail(new KafkaException("made up"));
        var failure = assertThrows(Exception.class, () -> runner.run(this.both()));

        Throwable cause = failure;
        while (cause.getCause() != null)
            cause = cause.getCause();
        assertInstanceOf(KafkaException.class, cause);
        assertEquals(0, this.broker.openConnections());
    }

    @ParameterizedTest @EnumSource
    void aTopicIsReadOnceByRun(Runner runner)
    {
        var kafka = Flow.open(this.connect());
        var failure = assertThrows(Exception.class, () -> runner.run(
            kafka.stream(FlowKafka.readAvailable("a")).sink(this::write),
            kafka.stream(FlowKafka.readAvailable("a")).sink(this::write)
        ));
        assertTrue(failure.getCause().getMessage().contains("already read"), failure.getCause()::toString);
    }

    /* The topic with the busy partitions makes the reader commit, and what it commits has the others too */
    @ParameterizedTest @EnumSource
    void aQuietTopicIsntReadAgain(Runner runner) throws Exception
    {
        this.broker.send("b", 0, "halt");
        this.runUntil(runner, () -> this.broker.isDone("b"), this.untilHalted());
        assertEquals(0, this.written.size());

        for (int week = 1; week < 4; week++)
        {
            this.broker.letAWeekGoBy();
            this.broker.send("a", 0, "a" + week);
            int records = week;
            int before = this.broker.commits().size();
            /* The stream of b may start after that of a, whose commit then doesn't have it: the next one does */
            this.runUntil(runner, () -> this.written.size() == records && this.broker.isDone("a") && this.isInACommit(before, "b"), this.untilHalted());
        }
        assertEquals(List.of("a1", "a2", "a3"), this.written);
        assertEquals(1, this.broker.delivered("b"));
    }

    /* Runs that all end that early would let the brokers forget where the topic is */
    @Test
    void aStreamThatStartsDuringTheLastPoll() throws Exception
    {
        var isPolling = new CountDownLatch(1);
        var reader = this.connect().extract();
        var closing = Thread.ofPlatform().unstarted(() -> {
            try {
                reader.close();
            }
            catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        /* Holds the poll until the reader waits for its end, to close */
        this.broker.sendWhen(() -> {
            isPolling.countDown();
            while (closing.getState() != Thread.State.WAITING)
                Thread.onSpinWait();
            return false;
        }, "a", 0, "a0");
        reader.read("a");
        isPolling.await();
        reader.read("b");
        closing.start();
        closing.join();

        assertTrue(this.isInACommit(0, "b"));
    }

    /* A job that has nothing to read says so too: the next one starts from there */
    @ParameterizedTest @EnumSource
    void aJobWithNothingToRead(Runner runner) throws Exception
    {
        this.broker.send("b", 0, "b0");
        for (int week = 0; week < 4; week++)
        {
            runner.run(Flow.open(this.connect()).stream(FlowKafka.readAvailable("b")).sink(this::write));
            this.broker.letAWeekGoBy();
        }
        assertEquals(List.of("b0"), this.written);
    }

    /* A record that a step fails on is read again, along with those after it, and what was done isn't */
    @ParameterizedTest @EnumSource
    void aStepThatFails(Runner runner) throws Exception
    {
        for (int i = 0; i < 20; i++)
            this.broker.send("b", 0, "b" + i);
        var fails = new AtomicBoolean(true);
        var flow = Flow.open(this.connect()).stream(FlowKafka.readAvailable("b")).setMaxParallelism(4).sink(record -> {
            if (fails.get() && record.offset() == 10)
                throw new IOException("made up");
            this.write(record);
        });
        assertThrows(RunException.class, () -> runner.run(flow));
        assertTrue(this.broker.committed("b", 0) <= 10, () -> "committed " + this.broker.committed("b", 0));
        assertEquals(0, this.broker.openConnections());

        fails.set(false);
        runner.run(flow);
        assertEquals(IntStream.range(0, 20).mapToObj(i -> "b" + i).collect(Collectors.toSet()), Set.copyOf(this.written));
        assertTrue(this.broker.isDone("b"));
    }

    /* What was written before the reader finds it is new to a group that only starts with what comes next */
    @ParameterizedTest @EnumSource
    void aPartitionIsAddedToATopicThatIsReadFromItsEnd(Runner runner) throws Exception
    {
        this.broker.readFromTheEnd();
        this.broker.send("b", 0, "old");
        var isAdded = new AtomicBoolean();
        this.runUntil(runner, () -> {
            /* The reader has started by then: what comes before that is old to it */
            if (this.broker.committed("b", 0) == 1 && isAdded.compareAndSet(false, true))
            {
                this.broker.send("b", 0, "b0");
                this.broker.addPartition("b");
                this.broker.send("b", 1, "b1");
            }
            return this.written.size() == 2;
        }, Flow.open(this.connect()).stream(FlowKafka.read("b")).sink(this::write));

        assertEquals(Set.of("b0", "b1"), Set.copyOf(this.written));
    }

    @Test
    void aBacklogDoesntFillTheMemory() throws Exception
    {
        for (int i = 0; i < 3_000; i++)
            this.broker.send("b", 0, "b" + i);
        try (var reader = this.connect().extract()) {
            var records = reader.read("b");
            while (this.broker.delivered("b") < 1_000)
                Thread.sleep(1);
            Thread.sleep(100);
            assertTrue(this.broker.delivered("b") < 1_010, () -> this.broker.delivered("b") + " in memory");

            int given = 0;
            while (given < 3_000)
            {
                if (records.next() instanceof Next.Item)
                    given++;
            }
        }
    }

    /* The other goes on */
    @Test
    void aTopicThatIsOverIsntReadAnyMore() throws Exception
    {
        var consumer = this.broker.consumer();
        try (var reader = new KafkaReader(consumer, KafkaProperties.of(Duration.ZERO))) {
            var a = reader.read("a");
            var b = (AutoCloseable) reader.read("b");
            b.close();
            /* A poll that began before that may still read it */
            while (!consumer.paused().contains(new TopicPartition("b", 0)))
                Thread.sleep(1);
            this.broker.send("b", 0, "b0");
            this.broker.send("a", 0, "a0");
            this.broker.send("a", 1, "a1");
            for (int given = 0; given < 2;)
            {
                if (a.next() instanceof Next.Item)
                    given++;
            }
        }
        assertEquals(0, this.broker.delivered("b"));
        assertEquals(0, this.broker.committed("b"));
    }

    /* An interruption would cut what is being written, and the next run would write it again */
    @ParameterizedTest @EnumSource
    void aRunThatIsEndedFinishesWhatItTook(Runner runner) throws Exception
    {
        for (int i = 0; i < 60; i++)
            this.broker.send("a", i % 2, "" + i);
        var begun = new CopyOnWriteArrayList<String>();
        Loader<ConsumerRecord<byte[], byte[]>> slowly = record -> {
            begun.add(new String(record.value()));
            Thread.sleep(10);
            this.write(record);
        };
        var run = runner.start(Flow.open(this.connect()).stream(FlowKafka.read("a")).setMaxParallelism(4).sink(slowly));
        this.await(() -> begun.size() > 5);
        assertTrue(run.end(Duration.ofSeconds(20)));
        assertEquals(Set.copyOf(begun), Set.copyOf(this.written));
        assertTrue(this.written.size() < 60);
        assertEquals(0, this.broker.openConnections());

        runner.run(Flow.open(this.connect()).stream(FlowKafka.readAvailable("a")).setMaxParallelism(4).sink(slowly));
        assertEquals(IntStream.range(0, 60).mapToObj(String::valueOf).sorted().toList(), this.written.stream().sorted().toList());
    }

    @ParameterizedTest @EnumSource
    void aQuietTopicEndsAtOnce(Runner runner) throws Exception
    {
        this.broker.send("b", 0, "b0");
        var run = runner.start(Flow.open(this.connect()).stream(FlowKafka.read("b")).sink(this::write));
        this.await(() -> !this.written.isEmpty());
        assertTrue(run.end(Duration.ofSeconds(20)));
        assertEquals(List.of("b0"), this.written);
    }

    @ParameterizedTest @EnumSource
    void aTopicThatDoesntExist(Runner runner)
    {
        this.broker.topic("none", 0);
        var failure = assertThrows(RunException.class, () -> runner.run(Flow.open(this.connect()).stream(FlowKafka.read("none")).sink(this::write)));
        assertEquals("the topic none has no partition: does it exist?", failure.getCause().getCause().getMessage());
        assertEquals(0, this.broker.openConnections());
    }

    private Node untilHalted()
    {
        var kafka = Flow.open(this.connect());
        var halt = kafka.stream(FlowKafka.read("b")).pipe(record -> new String(record.value()));
        return kafka.stream(FlowKafka.read("a")).until(halt, "halt"::equals).sink(this::write);
    }

    private boolean isInACommit(int after, String topic)
    {
        return this.broker.commits().stream().skip(after).flatMap(Set::stream).anyMatch(partition -> partition.topic().equals(topic));
    }

    private Extractor<KafkaReader> connect()
    {
        return this.connect(Duration.ZERO);
    }

    private Extractor<KafkaReader> connect(Duration idleAfter)
    {
        return () -> new KafkaReader(this.broker.consumer(), KafkaProperties.of(idleAfter));
    }

    private Node[] both()
    {
        var kafka = Flow.open(this.connect());
        return new Node[]{ kafka.stream(FlowKafka.read("a")).sink(this::write), kafka.stream(FlowKafka.read("b")).sink(this::write) };
    }

    private void write(ConsumerRecord<byte[], byte[]> record)
    {
        this.written.add(new String(record.value()));
    }

    /* These flows never end: they are interrupted, as an application that is told to stop does */
    private void await(BooleanSupplier isThere) throws InterruptedException
    {
        long start = System.nanoTime();
        while (!isThere.getAsBoolean())
        {
            assertTrue(System.nanoTime() - start < Duration.ofSeconds(20).toNanos(), () -> "it didn't get there, written " + this.written);
            Thread.sleep(5);
        }
    }

    private void runUntil(Runner runner, BooleanSupplier done, Node... nodes) throws Exception
    {
        var failure = new AtomicReference<Exception>();
        var run = Thread.ofVirtual().start(() -> {
            try {
                runner.run(nodes);
            }
            catch (Exception e) {
                failure.set(e);
            }
        });
        long start = System.nanoTime();
        while (!done.getAsBoolean() && run.isAlive() && System.nanoTime() - start < Duration.ofSeconds(20).toNanos())
            Thread.sleep(5);
        boolean isDone = done.getAsBoolean();
        run.interrupt();
        run.join();
        assertTrue(isDone, () -> "it didn't get there: " + failure.get() + ", written " + this.written);
    }
}
