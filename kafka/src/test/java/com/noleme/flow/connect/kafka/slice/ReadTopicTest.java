package com.noleme.flow.connect.kafka.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadTopicTest
{
    private final Broker broker = new Broker().topic("numbers", 2);

    /* Windows are made with the times of the records, whatever the partition: the last one isn't over */
    @ParameterizedTest @EnumSource
    void windowsOfATopic(Runner runner) throws Exception
    {
        for (int i = 0; i < 25; i++)
            this.broker.send("numbers", i % 2, Instant.ofEpochSecond(i), "" + i);
        var sums = new CopyOnWriteArrayList<Integer>();
        runner.run(this.numbers().accumulate(Window.tumbling(Duration.ofSeconds(10)), (_, items) -> sum(items)).sink(sums::add));

        assertEquals(List.of(45, 145), sums);
        /* What isn't in a result is read again */
        assertEquals(20, this.broker.committed("numbers"));
    }

    /* Several at once, and never two of the same key */
    @ParameterizedTest @EnumSource
    void recordsWithTheSameKeyInOrder(Runner runner) throws Exception
    {
        for (int i = 0; i < 40; i++)
            this.broker.sendWithKey("numbers", i % 2, Instant.ofEpochSecond(i), "" + i % 3, "" + i);
        var handled = new CopyOnWriteArrayList<Integer>();
        var inProgress = new AtomicInteger();
        var most = new AtomicInteger();
        /* The first of each key waits for the others: otherwise, one may be done before the next one is there */
        var together = new CountDownLatch(runner == Runner.SERIAL ? 1 : 3);
        runner.run(this.numbers(4).sink(i -> {
            most.accumulateAndGet(inProgress.incrementAndGet(), Math::max);
            together.countDown();
            together.await(10, TimeUnit.SECONDS);
            /* The first ones take the longest: without the keys, those after them would overtake them */
            Thread.sleep(i < 3 ? 20 : 1);
            handled.add(i);
            inProgress.decrementAndGet();
        }));

        for (int key = 0; key < 3; key++)
        {
            int one = key;
            assertEquals(IntStream.range(0, 40).filter(i -> i % 3 == one).boxed().toList(), handled.stream().filter(i -> i % 3 == one).toList());
        }
        assertEquals(runner == Runner.SERIAL ? 1 : 3, most.get());
    }

    @ParameterizedTest @EnumSource
    void aValueThatCantBeRead(Runner runner)
    {
        this.broker.send("numbers", 0, Instant.EPOCH, "oops");
        var failure = assertThrows(RunException.class, () -> runner.run(this.numbers().sink(_ -> {})));
        assertTrue(failure.getMessage().contains("(in read topic#1"), failure.getMessage());
        assertEquals(0, this.broker.committed("numbers"));
        assertEquals(0, this.broker.openConnections());
    }

    private FlowOut<Integer> numbers()
    {
        return this.numbers(8);
    }

    private FlowOut<Integer> numbers(int maxParallelism)
    {
        return Flow.open(() -> new KafkaReader(this.broker.consumer(), Duration.ZERO))
            .pipe(new ReadTopic<>(FlowKafka.readAvailable("numbers"), value -> Integer.parseInt(new String(value)), Watermarks.bounded(Duration.ofSeconds(1)), maxParallelism))
        ;
    }

    private static int sum(Collection<Integer> numbers)
    {
        return numbers.stream().mapToInt(Integer::intValue).sum();
    }
}
