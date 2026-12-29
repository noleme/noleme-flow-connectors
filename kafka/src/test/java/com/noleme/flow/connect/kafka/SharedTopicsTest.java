package com.noleme.flow.connect.kafka;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.node.Node;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Instances of a flow that share its topics.
 */
class SharedTopicsTest
{
    private static final int PARTITIONS = 4;
    private static final int RECORDS = 600;
    private static final Duration IDLE_AFTER = Duration.ofMillis(400);

    private final Broker broker = new Broker().topic("orders", PARTITIONS).topic("payments", PARTITIONS).topic("rates", 1);
    /* What each instance wrote */
    private final Map<String, Set<String>> written = new ConcurrentHashMap<>();
    private final List<Instance> instances = new ArrayList<>();
    /* What idleAfter goes by. It only moves when a test says so: a stream that a slow machine holds back isn't idle */
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);
    private final CountDownLatch paid = new CountDownLatch(1);

    /* Each order is paid 5 s later, and only 1 s apart from others: an instance that takes a partition over needs what the last one read */
    @ParameterizedTest @EnumSource
    void noMatchIsLostAsInstancesComeAndGo(Runner runner) throws Exception
    {
        var first = this.start(runner, "first");
        this.send(0, RECORDS / 3);
        this.await(() -> this.all().size() > RECORDS / 6);
        var second = this.start(runner, "second");
        this.start(runner, "third");
        this.send(RECORDS / 3, 2 * RECORDS / 3);
        this.await(() -> this.instances.stream().allMatch(instance -> !this.written.get(instance.name()).isEmpty()));
        first.stop();
        this.send(2 * RECORDS / 3, RECORDS);
        second.stop();
        var expected = IntStream.range(0, RECORDS - 5).mapToObj(i -> "order " + i + ", payment " + i).collect(Collectors.toSet());
        this.await(() -> this.all().containsAll(expected));
        this.instances.getLast().stop();

        assertEquals(expected, this.all());
        assertEquals(0, this.broker.openConnections());
    }

    /* Longer than idleAfter: once the partitions are there, an order still waits for a payment that comes a bit later */
    @ParameterizedTest @EnumSource
    void streamsArentIdleWhileTheGroupDeals(Runner runner) throws Exception
    {
        this.broker.dealAfter(Duration.ofDays(1));
        this.sendAPaymentAfterItsOrder();
        var instance = this.start(runner, "first", this.arePaid("first"));
        this.passIdleAfter();
        this.broker.dealAfter(Duration.ZERO);
        this.awaitThePaidOrder();
        instance.stop();

        assertEquals(Set.of("true"), this.all());
    }

    /* Its streams are idle by the time it gets a partition */
    @ParameterizedTest @EnumSource
    void anInstanceThatHadNoPartition(Runner runner) throws Exception
    {
        this.broker.topic("orders", 1).topic("payments", 1);
        var first = this.start(runner, "first", this.arePaid("first"));
        this.await(() -> this.broker.isDealt(1));
        var second = this.start(runner, "second", this.arePaid("second"));
        this.await(() -> this.broker.isDealt(2));
        this.passIdleAfter();
        first.stop();
        this.sendAPaymentAfterItsOrder();
        this.awaitThePaidOrder();
        second.stop();

        assertEquals(Set.of("true"), this.written.get("second"));
    }

    /* The group waits for them, so that nothing is handled twice. An interrupt doesn't: what just ended may not be committed */
    @ParameterizedTest @EnumSource
    void recordsInProgressEndBeforeThePartitionsGo(Runner runner) throws Exception
    {
        var byFirst = new CopyOnWriteArrayList<String>();
        var bySecond = new CopyOnWriteArrayList<String>();
        for (int i = 0; i < 100; i++)
            this.broker.send("orders", i % PARTITIONS, Instant.ofEpochSecond(i), "order " + i);
        var first = this.start(runner, "first", this.slowly(byFirst));
        this.await(() -> byFirst.size() > 10);
        var second = this.start(runner, "second", this.slowly(bySecond));
        this.await(() -> this.broker.committed("orders") > 60);
        assertNoneTwice(Stream.concat(byFirst.stream(), bySecond.stream()).toList());

        first.stop();
        this.await(() -> this.broker.isDone("orders"));
        second.stop();
        assertNoneTwice(byFirst);
        assertNoneTwice(bySecond);
        assertEquals(100, Stream.concat(byFirst.stream(), bySecond.stream()).distinct().count());
    }

    /* It froze, or lost the brokers. What it had in progress is another one's by then, and can't be committed */
    @ParameterizedTest @EnumSource
    void aGroupThatGoesOnWithoutAnInstance(Runner runner) throws Exception
    {
        var handled = new CopyOnWriteArrayList<String>();
        var isDone = new CountDownLatch(1);
        this.broker.send("orders", 0, Instant.ofEpochSecond(1), "order 1");
        var instance = this.start(runner, "first", Flow.open(this.share("orders")).stream(FlowKafka.read("orders")).sink(record -> {
            handled.add(new String(record.value()));
            isDone.await();
        }));
        this.await(() -> handled.size() == 1);
        this.broker.expel();
        this.await(() -> this.broker.isDealt(1));
        assertEquals(1, handled.size());
        assertFalse(this.broker.isDone("orders"));

        isDone.countDown();
        this.await(() -> this.broker.isDone("orders"));
        assertEquals(List.of("order 1", "order 1"), handled);
        instance.stop();
    }

    /* What another instance did meanwhile stays done */
    @ParameterizedTest @EnumSource
    void aPartitionThatComesBack(Runner runner) throws Exception
    {
        var handled = new CopyOnWriteArrayList<String>();
        for (int i = 0; i < 2; i++)
            this.broker.send("orders", i, Instant.ofEpochSecond(1), "before");
        var first = this.start(runner, "first", this.slowly(handled));
        this.await(() -> this.broker.committed("orders") == 2);
        var second = this.start(runner, "second", this.slowly(handled));
        this.await(() -> this.broker.isDealt(2));
        for (int i = 0; i < 2; i++)
            this.broker.send("orders", i, Instant.ofEpochSecond(2), "meanwhile");
        this.await(() -> this.broker.committed("orders") == 4);
        second.stop();
        this.await(() -> this.broker.isDealt(1));
        this.broker.send("orders", 0, Instant.ofEpochSecond(3), "after");
        this.await(() -> this.broker.committed("orders", 0) == 3);

        assertEquals(2, this.broker.committed("orders", 1));
        first.stop();
        assertEquals(List.of("before", "before", "meanwhile", "meanwhile", "after"), handled);
    }

    /* The partitions of an instance that had none, and their first record, may come together while a stream waits for one: it would
       be lost to a stream that is about to go back. The stream is on a virtual thread, as in a flow, and has to wait for a carrier */
    @RepeatedTest(5)
    void aRecordThatComesWithItsPartition() throws Exception
    {
        this.broker.topic("orders", 1).topic("payments", 1);
        try (var other = this.broker.consumer(); var reader = this.share("orders", "payments").extract()) {
            other.subscribe(List.of("orders", "payments"));
            other.poll(Duration.ZERO);
            var orders = reader.read("orders");
            var payments = reader.read("payments");
            this.await(() -> {
                other.poll(Duration.ZERO);
                return next(orders, payments) instanceof Next.Skip;
            });

            var given = new CopyOnWriteArrayList<Next<?>>();
            Thread.ofVirtual().start(() -> {
                while (given.size() < 2)
                    Optional.of(next(orders, payments)).filter(next -> !(next instanceof Next.Skip)).ifPresent(given::add);
            });
            var isBusy = new AtomicBoolean(true);
            for (int i = 0; i < 2 * Runtime.getRuntime().availableProcessors(); i++)
            {
                Thread.ofVirtual().start(() -> {
                    while (isBusy.get())
                        Thread.onSpinWait();
                });
            }
            this.broker.send("orders", 0, Instant.ofEpochSecond(1), "order 1");
            other.close();
            this.await(() -> this.broker.delivered("orders") == 1);
            isBusy.set(false);

            this.await(() -> given.size() == 2);
            assertInstanceOf(Next.Restart.class, given.getFirst());
            assertInstanceOf(Next.Item.class, given.getLast());
        }
    }

    /* Its streams had time to become idle, and nothing came of them: what comes of the partitions that it gets would go through without
       waiting for its match. The group is quick, so no stream has seen that it had no partition for a moment */
    @RepeatedTest(5)
    void streamsStartOverEachTimeTheGroupDeals() throws Exception
    {
        try (var reader = this.share("orders", "payments").extract()) {
            var orders = reader.read("orders");
            var payments = reader.read("payments");
            this.await(() -> next(orders, payments) instanceof Next.Skip);

            var isOver = new AtomicBoolean();
            var other = Thread.ofPlatform().start(() -> {
                try (var consumer = this.broker.consumer()) {
                    consumer.subscribe(List.of("orders", "payments"));
                    while (!isOver.get())
                        consumer.poll(Duration.ZERO);
                }
            });
            this.await(() -> next(orders, payments) instanceof Next.Restart);
            isOver.set(true);
            other.join();
        }
    }

    /* As the runtime does: both go back once one has to */
    private static Next<?> next(Generator<ConsumerRecord<byte[], byte[]>> stream, Generator<ConsumerRecord<byte[], byte[]>> other)
    {
        try {
            var next = stream.next();
            if (next instanceof Next.Restart)
            {
                ((Rewindable) stream).rewind();
                ((Rewindable) other).rewind();
            }
            return next;
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /* Nobody would tell that it went back, and the group would wait two minutes for it */
    @Test
    void aStreamThatIsOverKeepsNoOneWaiting() throws Exception
    {
        this.broker.send("orders", 0, Instant.ofEpochSecond(1), "order 1");
        try (var reader = this.share("orders", "payments").extract(); var other = this.broker.consumer()) {
            var orders = reader.read("orders");
            this.await(() -> next(orders, orders) instanceof Next.Item);
            ((AutoCloseable) orders).close();

            other.subscribe(List.of("orders", "payments"));
            this.await(() -> {
                other.poll(Duration.ZERO);
                return !other.assignment().isEmpty();
            });
        }
    }

    /* On the parallel runtime, the partitions may come before the loop knows that a stream starts over */
    @Test
    void nothingIsGivenUntilEachStreamWentBack() throws Exception
    {
        this.broker.dealAfter(Duration.ofMillis(100));
        this.broker.send("payments", 0, Instant.ofEpochSecond(1), "payment 1");
        try (var reader = this.share("orders", "payments").extract())
        {
            var orders = reader.read("orders");
            var payments = reader.read("payments");
            assertInstanceOf(Next.Restart.class, orders.next());
            this.await(() -> this.broker.delivered("payments") == 1);
            for (int i = 0; i < 5; i++)
                assertInstanceOf(Next.Restart.class, payments.next());

            ((Rewindable) orders).rewind();
            ((Rewindable) payments).rewind();
            this.await(() -> {
                try {
                    return payments.next() instanceof Next.Item<?>;
                }
                catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        }
    }

    /* A stream that is joined with one of another reader would miss what that one had let go of */
    @Test
    void onlyTheGroupMakesStreamsStartOver() throws Exception
    {
        this.broker.send("orders", 0, Instant.ofEpochSecond(1), "order 1");
        try (var reader = this.share("orders").extract()) {
            var orders = reader.read("orders");
            this.await(() -> next(orders, orders) instanceof Next.Item);
            assertRefused("one that this reader doesn't have", ((Rewindable) orders)::rewind);
        }
    }

    /* The rest would go on with what it had, and the streams start over together */
    @Test
    void partitionsAreTakenBackTogether() throws Exception
    {
        var names = Set.of("orders", "payments");
        var consumer = this.broker.consumer();
        try (var reader = new KafkaReader(consumer, KafkaProperties.of(Duration.ZERO), names)) {
            var topics = new SharedTopics(names, consumer, reader);
            var assigned = Stream.of("orders", "payments").flatMap(topic -> Stream.of(new TopicPartition(topic, 0), new TopicPartition(topic, 1))).toList();
            topics.onPartitionsAssigned(assigned);
            assertRefused("start over together", () -> topics.onPartitionsRevoked(assigned.subList(0, 1)));
            topics.onPartitionsRevoked(assigned);
        }
    }

    @ParameterizedTest @EnumSource
    void topicsNeedTheSameNumberOfPartitions(Runner runner) throws Exception
    {
        this.broker.addPartition("payments");
        assertTrue(this.failure(runner).contains("same number of partitions"));
    }

    @ParameterizedTest @EnumSource
    void partitionsAreDealtByNumber(Runner runner) throws Exception
    {
        this.broker.dealOneByOne();
        /* Two instances would get the same numbers by chance */
        this.start(runner, "first");
        this.start(runner, "second");
        assertTrue(this.failure(runner).contains("different partitions of each topic"));
    }

    /* It would be read whole, and what it had let go of can't come again for the partitions that an instance takes over */
    @ParameterizedTest @EnumSource
    void aTopicOfAnotherReaderCantBeJoined(Runner runner)
    {
        this.broker.send("orders", 0, Instant.ofEpochSecond(1), "order");
        this.broker.send("rates", 0, Instant.ofEpochSecond(1), "rate");
        var orders = timed(Flow.open(this.share("orders")).stream(FlowKafka.read("orders")));
        var rates = timed(Flow.open(this.connect()).stream(FlowKafka.read("rates")));
        var failure = assertThrows(Exception.class, () -> runner.run(orders.join(Window.latest(rates), (order, _) -> order).sink(_ -> {})));

        assertTrue(rootOf(failure).contains("isn't Rewindable"), () -> rootOf(failure));
        assertEquals(0, this.broker.openConnections());
    }

    @ParameterizedTest @EnumSource
    void aTopicThatIsntShared(Runner runner)
    {
        assertRefused("isn't among those", () -> runner.run(Flow.open(this.share("orders")).stream(FlowKafka.read("rates")).sink(_ -> {})));
        assertRefused("is shared", () -> runner.run(Flow.open(this.share("orders")).stream(FlowKafka.readAvailable("orders")).sink(_ -> {})));
        /* Related, or the pipeline runtime would only run the first one */
        var kafka = Flow.open(this.share("orders"));
        var twice = kafka.stream(FlowKafka.read("orders")).join(Window.soFar(kafka.stream(FlowKafka.read("orders"))), (order, _) -> order);
        assertRefused("already read", () -> runner.run(twice.sink(_ -> {})));
    }

    @Test
    void settingsThatCantBeShared()
    {
        Map<String, Object> group = Map.of("bootstrap.servers", "localhost:1", "group.id", "shop");
        FlowKafka.share(group, KafkaProperties.of(Duration.ZERO), "orders");
        assertThrows(IllegalArgumentException.class, () -> FlowKafka.share(group, KafkaProperties.of(Duration.ZERO)));
        for (var other : Map.of("partition.assignment.strategy", "org.apache.kafka.clients.consumer.CooperativeStickyAssignor", "group.protocol", "consumer").entrySet())
        {
            var settings = new HashMap<>(group);
            settings.put(other.getKey(), other.getValue());
            var refusal = assertThrows(IllegalArgumentException.class, () -> FlowKafka.share(settings, KafkaProperties.of(Duration.ZERO), "orders"));
            assertTrue(refusal.getMessage().contains(other.getKey()));
        }
    }

    private Extractor<KafkaReader> connect()
    {
        return () -> new KafkaReader(this.broker.consumer(), KafkaProperties.of(Duration.ZERO));
    }

    private Extractor<KafkaReader> share(String... topics)
    {
        return () -> new KafkaReader(this.broker.consumer(), KafkaProperties.of(Duration.ZERO), Set.of(topics));
    }

    private Node slowly(List<String> handled)
    {
        return Flow.open(this.share("orders")).stream(FlowKafka.read("orders")).setMaxParallelism(4).sink(record -> {
            Thread.sleep(5);
            handled.add(new String(record.value()));
        });
    }

    private void send(int from, int to)
    {
        for (int i = from; i < to; i++)
        {
            this.broker.send("orders", i % PARTITIONS, Instant.ofEpochSecond(i), "order " + i);
            /* The same partition, a while later */
            if (i >= 5)
                this.broker.send("payments", (i - 5) % PARTITIONS, Instant.ofEpochSecond(i), "payment " + (i - 5));
        }
    }

    /* The pauses let the streams see that they are quiet, before and after: if they are too short, the test only shows less */
    private void passIdleAfter() throws InterruptedException
    {
        Thread.sleep(100);
        this.now.updateAndGet(now -> now.plus(IDLE_AFTER.multipliedBy(2)));
        Thread.sleep(100);
    }

    private void sendAPaymentAfterItsOrder()
    {
        this.broker.send("orders", 0, Instant.ofEpochSecond(10), "order 1");
        this.broker.sendWhen(new After(() -> this.broker.delivered("orders") > 0, IDLE_AFTER.dividedBy(4)), "payments", 0, Instant.ofEpochSecond(9), "payment 1");
    }

    /* Once it has its payment, the order still waits for another one, until that stream is idle */
    private void awaitThePaidOrder() throws InterruptedException
    {
        this.await(() -> this.paid.getCount() == 0);
        this.await(() -> {
            this.now.updateAndGet(now -> now.plus(IDLE_AFTER));
            return !this.all().isEmpty();
        });
    }

    private Node arePaid(String instance)
    {
        var kafka = Flow.open(this.share("orders", "payments"));
        var payments = timed(kafka.stream(FlowKafka.read("payments"))).pipe(payment -> {
            this.paid.countDown();
            return payment;
        });
        return timed(kafka.stream(FlowKafka.read("orders")))
            .join(Window.before(Duration.ofSeconds(10), payments).latest().on(SharedTopicsTest::number, SharedTopicsTest::number), (order, payment) -> payment.isPresent())
            .sink(isPaid -> this.written.get(instance).add("" + isPaid))
        ;
    }

    private Node pairs(String instance)
    {
        var kafka = Flow.open(this.share("orders", "payments"));
        var payments = timed(kafka.stream(FlowKafka.read("payments")));
        return timed(kafka.stream(FlowKafka.read("orders")))
            .join(Window.after(Duration.ofSeconds(10), payments).on(SharedTopicsTest::number, SharedTopicsTest::number), (order, payment) -> new String(order.value()) + ", " + new String(payment.value()))
            .sink(pair -> this.written.get(instance).add(pair))
        ;
    }

    private static FlowOut<ConsumerRecord<byte[], byte[]>> timed(FlowOut<ConsumerRecord<byte[], byte[]>> records)
    {
        return records.timed(FlowKafka.time(), Watermarks.bounded(Duration.ofSeconds(PARTITIONS)).idleAfter(IDLE_AFTER));
    }

    private static String number(ConsumerRecord<byte[], byte[]> record)
    {
        return new String(record.value()).split(" ")[1];
    }

    private Set<String> all()
    {
        return this.written.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
    }

    private Instance start(Runner runner, String name)
    {
        return this.start(runner, name, this.pairs(name));
    }

    private Instance start(Runner runner, String name, Node flow)
    {
        this.written.put(name, ConcurrentHashMap.newKeySet());
        var failure = new AtomicReference<Exception>();
        var instance = new Instance(name, failure, Thread.ofVirtual().start(() -> {
            try {
                runner.run((InstantSource) this.now::get, flow);
            }
            catch (Exception e) {
                failure.set(e);
            }
        }));
        this.instances.add(instance);
        return instance;
    }

    private String failure(Runner runner) throws Exception
    {
        this.start(runner, "last");
        /* Once one has failed, the others may do without it */
        this.await(() -> this.instances.stream().anyMatch(instance -> instance.failure().get() != null));
        var failure = this.instances.stream().map(instance -> instance.failure().get()).filter(Objects::nonNull).findFirst().orElseThrow();
        this.instances.forEach(Instance::interrupt);
        return rootOf(failure);
    }

    private void await(BooleanSupplier condition) throws InterruptedException
    {
        long start = System.nanoTime();
        while (!condition.getAsBoolean())
        {
            Thread.sleep(5);
            var failures = this.instances.stream().map(instance -> Optional.ofNullable(instance.failure().get())).flatMap(Optional::stream).toList();
            assertTrue(System.nanoTime() - start < Duration.ofSeconds(20).toNanos(), () -> "it didn't get there: " + this.all().size() + " pairs, " + failures);
        }
    }

    private static void assertNoneTwice(List<String> handled)
    {
        assertEquals(handled.stream().distinct().toList(), handled);
    }

    private static void assertRefused(String why, Executable run)
    {
        var message = rootOf(assertThrows(Exception.class, run));
        assertTrue(message.contains(why), message);
    }

    private static String rootOf(Throwable failure)
    {
        var cause = failure;
        while (cause.getCause() != null)
            cause = cause.getCause();
        return cause.getMessage();
    }

    /**
     * Holds for good once a condition has held for a while.
     */
    private static final class After implements BooleanSupplier
    {
        private final BooleanSupplier condition;
        private final Duration wait;
        private long since;

        After(BooleanSupplier condition, Duration wait)
        {
            this.condition = condition;
            this.wait = wait;
        }

        @Override
        public synchronized boolean getAsBoolean()
        {
            if (this.since == 0 && this.condition.getAsBoolean())
                this.since = System.nanoTime();
            return this.since != 0 && System.nanoTime() - this.since >= this.wait.toNanos();
        }
    }

    private record Instance(String name, AtomicReference<Exception> failure, Thread thread)
    {
        /* As an application that is told to stop does */
        void stop() throws InterruptedException
        {
            assertNull(this.failure.get());
            this.interrupt();
            this.thread.join();
        }

        void interrupt()
        {
            this.thread.interrupt();
        }
    }
}
