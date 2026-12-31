package com.noleme.flow.connect.commons.generator;

import com.noleme.flow.Endable;
import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.interruption.InterruptionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BatchGeneratorTest
{
    /* The items that are done, from the runtime's thread */
    private final List<Integer> done = Collections.synchronizedList(new ArrayList<>());

    @Test
    void batches() throws Exception
    {
        assertEquals("[1, 2] [3] end", this.read(item(1), item(2), item(3), Next.end()));
        assertEquals("[1, 2] end", this.read(item(1), item(2), Next.end()));
        assertEquals("end", this.read(Next.end()));
        assertThrows(IllegalArgumentException.class, () -> BatchGenerator.of(Next::end, 0));
    }

    /* A source that has nothing at hand doesn't hold what came before, and one that stops isn't one that ends */
    @Test
    void quietAndStopped() throws Exception
    {
        assertEquals("[1] skip [2] stop", this.read(item(1), Next.skip(), Next.skip(), item(2), Next.stop()));
    }

    @Test
    void theItemsOfABatchAreDoneWithIt() throws Exception
    {
        var source = List.of(this.tracked(1), this.tracked(2), Next.<Integer>end()).iterator();
        var batch = (Next.Item<List<Integer>>) BatchGenerator.of(source::next, 2).next();
        assertEquals(List.of(), this.done);
        batch.onDone().orElseThrow().run();
        assertEquals(List.of(1, 2), this.done);
    }

    /* It comes again, as it isn't done */
    @Test
    void whatABatchHadIsLeftOutIfItsStreamStartsOver() throws Exception
    {
        assertEquals("restart [1, 2] end", this.read(item(1), Next.restart(), item(1), item(2), Next.end()));
    }

    /* Around a source that starts over once, as a reader whose partitions are dealt again */
    @ParameterizedTest @EnumSource
    void aSourceThatStartsOver(Runner runner) throws Exception
    {
        assertFalse(BatchGenerator.of(Next::<Integer>end, 2) instanceof Rewindable);
        var source = new Rewinding();
        var written = Collections.synchronizedList(new ArrayList<Integer>());
        runner.run(Flow.stream(() -> BatchGenerator.of(source, 2)).sink(written::addAll));

        /* 2 was in a batch that wasn't complete */
        assertEquals(List.of(0, 1, 2, 3, 4), written);
        assertEquals(1, source.closed.get());
    }

    /* It is only told if it can be: a file goes on to its end */
    @ParameterizedTest @EnumSource
    void aSourceThatIsTold(Runner runner) throws Exception
    {
        assertFalse(BatchGenerator.of(Next::<Integer>end, 2) instanceof Endable);
        for (Generator<Integer> source : List.of(new Queue(), new SharedQueue(new Queue())))
        {
            var written = Collections.synchronizedList(new ArrayList<List<Integer>>());
            var run = runner.start(Flow.stream(() -> BatchGenerator.of(source, 100)).sink(written::add));
            while (written.isEmpty())
                Thread.sleep(1);
            assertTrue(run.end(Duration.ofSeconds(20)));
            /* What it already took comes, in a batch that isn't full */
            assertEquals(List.of(-1, -2), written.getLast());
        }
    }

    @ParameterizedTest @EnumSource
    void inAFlow(Runner runner) throws Exception
    {
        var source = new Source(1_050, Next::end);
        var batches = Flow.stream(() -> BatchGenerator.of(source, 100)).setMaxParallelism(4)
            .pipe(batch -> batch.stream().mapToInt(Integer::intValue).sum() + ":" + batch.size())
            .accumulate((Collection<String> all) -> List.copyOf(all))
            .collect()
        ;
        var expected = IntStream.range(0, 11)
            .mapToObj(i -> IntStream.range(i * 100, Math.min(1_050, i * 100 + 100)).sum() + ":" + (i < 10 ? 100 : 50))
            .toList()
        ;
        assertEquals(expected, runner.run(batches).get(batches));
        assertEquals(IntStream.range(0, 1_050).boxed().toList(), this.done.stream().sorted().toList());
        assertEquals(1, source.closed.get());
    }

    /* An interruption is a stop, for a generator: what came before it goes through, as it does without batches */
    @ParameterizedTest @EnumSource
    void aSourceThatInterrupts(Runner runner) throws Exception
    {
        for (int size : List.of(1, 2, 3, 10))
        {
            var source = new Source(3, () -> {
                throw InterruptionException.interrupt();
            });
            var items = Flow.stream(() -> BatchGenerator.of(source, size))
                .accumulate((Collection<List<Integer>> all) -> all.stream().flatMap(Collection::stream).toList())
                .collect()
            ;
            assertEquals(List.of(0, 1, 2), runner.run(items).get(items));
            assertEquals(1, source.closed.get());
        }
    }

    @ParameterizedTest @EnumSource
    void aSourceThatFails(Runner runner)
    {
        var source = new Source(3, () -> {
            throw new IOException("dropped");
        });
        var failure = assertThrows(RunException.class, () -> runner.run(Flow.stream(() -> BatchGenerator.of(source, 2)).accumulate()));
        assertEquals("dropped", failure.getCause().getMessage());
        assertEquals(1, source.closed.get());
        assertEquals(List.of(), this.done);
    }

    private Next<Integer> tracked(int value)
    {
        return Next.item(value).onDone(() -> this.done.add(value));
    }

    private static Next<Integer> item(int value)
    {
        return Next.item(value);
    }

    @SafeVarargs
    private String read(Next<Integer>... source) throws Exception
    {
        Iterator<Next<Integer>> nexts = List.of(source).iterator();
        var batches = BatchGenerator.of(nexts::next, 2);
        var read = new ArrayList<String>();
        while (true)
        {
            switch (batches.next())
            {
                case Next.Item<List<Integer>>(var values, _) -> read.add(values.toString());
                case Next.Skip<List<Integer>>() -> read.add("skip");
                case Next.Restart<List<Integer>>() -> read.add("restart");
                case Next.Stop<List<Integer>>() -> {
                    read.add("stop");
                    return String.join(" ", read);
                }
                case Next.End<List<Integer>>() -> {
                    read.add("end");
                    return String.join(" ", read);
                }
            }
        }
    }

    /* Numbers from 0, then something else. It has to be closed, as a consumer or a cursor */
    private final class Source implements Generator<Integer>, AutoCloseable
    {
        private final int size;
        private final Generator<Integer> then;
        private final AtomicInteger closed = new AtomicInteger();
        private int next;

        Source(int size, Generator<Integer> then)
        {
            this.size = size;
            this.then = then;
        }

        @Override
        public Next<Integer> next() throws Exception
        {
            return this.next < this.size ? BatchGeneratorTest.this.tracked(this.next++) : this.then.next();
        }

        @Override
        public void close()
        {
            this.closed.incrementAndGet();
        }
    }

    /* Numbers, endlessly. It has two more at hand once it is told */
    private static final class Queue implements Generator<Integer>, Endable
    {
        private boolean isTold;
        private int next;

        @Override
        public Next<Integer> next() throws InterruptedException
        {
            if (!this.isTold)
            {
                Thread.sleep(1);
                return ++this.next % 3 == 0 ? Next.skip() : Next.item(this.next);
            }
            this.next = Math.min(this.next, 0) - 1;
            return this.next < -2 ? Next.stop() : Next.item(this.next);
        }

        @Override
        public void end()
        {
            this.isTold = true;
        }
    }

    private record SharedQueue(Queue queue) implements Generator<Integer>, Rewindable, Endable
    {
        @Override
        public Next<Integer> next() throws InterruptedException
        {
            return this.queue.next();
        }

        @Override
        public void rewind() {}

        @Override
        public void end()
        {
            this.queue.end();
        }
    }

    /* Numbers from 0 to 4. As it has given three, it goes back to the first one that isn't done */
    private static final class Rewinding implements Generator<Integer>, Rewindable, AutoCloseable
    {
        private final Set<Integer> done = ConcurrentHashMap.newKeySet();
        private final AtomicInteger closed = new AtomicInteger();
        private boolean hasStartedOver;
        private int next;

        @Override
        public Next<Integer> next()
        {
            if (this.next == 3 && !this.hasStartedOver)
                return Next.restart();
            if (this.next == 5)
                return Next.end();
            int value = this.next++;
            return Next.item(value).onDone(() -> this.done.add(value));
        }

        @Override
        public void rewind()
        {
            this.hasStartedOver = true;
            this.next = 0;
            while (this.done.contains(this.next))
                this.next++;
        }

        @Override
        public void close()
        {
            this.closed.incrementAndGet();
        }
    }
}
