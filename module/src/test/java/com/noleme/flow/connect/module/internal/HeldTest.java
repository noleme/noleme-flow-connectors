package com.noleme.flow.connect.module.internal;

import com.noleme.flow.Endable;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import com.noleme.flow.connect.module.run.Pace;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class HeldTest
{
    @Test
    void aStreamThatIsHeldBackIsStillClosedAndRewound() throws Exception
    {
        var calls = new ArrayList<String>();
        var held = Held.of(new Source(calls), false, () -> Pace.STOP);
        assertEquals(Next.stop(), held.next());
        ((Rewindable) held).rewind();
        ((AutoCloseable) held).close();
        assertEquals(List.of("rewound", "closed"), calls);
        /* The runtime would take it for one that can start over */
        assertFalse(Held.of(Next::end, false, () -> Pace.GO_ON) instanceof Rewindable);
    }

    /* Whether someone ends it, or the whole run. It has something to give before it stops */
    @Test
    void aStreamThatCanBeToldGivesWhatItTook() throws Exception
    {
        var pace = new AtomicReference<>(Pace.GO_ON);
        var calls = new ArrayList<String>();
        var held = Held.of(new Queue(calls), true, pace::get);
        assertEquals(Next.item("next"), held.next());
        pace.set(Pace.STOP);
        assertEquals(List.of(Next.item("last"), Next.stop()), List.of(held.next(), held.next()));
        ((Endable) held).end();
        assertEquals(List.of("told", "gave the last"), calls);
    }

    @Test
    void aStreamOnHoldGoesOnToItsEndOnceTheRunEnds() throws Exception
    {
        var calls = new ArrayList<String>();
        var queue = Held.of(new Queue(calls), true, () -> Pace.WAIT);
        assertEquals(Next.skip(), queue.next());
        ((Endable) queue).end();
        assertEquals(List.of(Next.item("last"), Next.stop()), List.of(queue.next(), queue.next()));

        /* A file isn't cut in the middle */
        var lines = List.of(Next.item("1"), Next.item("2"), Next.<String>end()).iterator();
        var file = Held.of(lines::next, false, () -> Pace.WAIT);
        assertEquals(Next.skip(), file.next());
        assertInstanceOf(Endable.class, file).end();
        assertEquals(List.of(Next.item("1"), Next.item("2"), Next.end()), List.of(file.next(), file.next(), file.next()));

        /* Nothing would end this one */
        var ticks = Held.of(() -> Next.item("tick"), true, () -> Pace.GO_ON);
        assertEquals(Next.item("tick"), ticks.next());
        ((Endable) ticks).end();
        assertEquals(Next.stop(), ticks.next());
    }

    /** Stands for a reader that can go back to what isn't done, such as one of a topic. */
    private record Source(List<String> calls) implements Generator<Object>, Rewindable, AutoCloseable
    {
        @Override
        public Next<Object> next()
        {
            throw new AssertionError("It is asked, and was stopped");
        }

        @Override
        public void rewind()
        {
            this.calls.add("rewound");
        }

        @Override
        public void close()
        {
            this.calls.add("closed");
        }
    }

    /** Gives what it already took, once it is told. */
    private record Queue(List<String> calls) implements Generator<String>, Endable
    {
        @Override
        public Next<String> next()
        {
            return this.calls.isEmpty() ? Next.item("next") : this.calls.size() > 1 ? Next.stop() : this.last();
        }

        private Next<String> last()
        {
            this.calls.add("gave the last");
            return Next.item("last");
        }

        @Override
        public void end()
        {
            this.calls.add("told");
        }
    }
}
