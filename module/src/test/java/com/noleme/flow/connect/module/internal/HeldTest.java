package com.noleme.flow.connect.module.internal;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.generator.Rewindable;
import com.noleme.flow.connect.module.run.Pace;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class HeldTest
{
    @Test
    void aStreamThatIsHeldBackIsStillClosedAndRewound() throws Exception
    {
        var calls = new ArrayList<String>();
        var held = Held.of(new Source(calls), () -> Pace.STOP);
        assertEquals(Next.stop(), held.next());
        ((Rewindable) held).rewind();
        ((AutoCloseable) held).close();
        assertEquals(List.of("rewound", "closed"), calls);
        /* The runtime would take it for one that can start over */
        assertFalse(Held.of(Next::end, () -> Pace.GO_ON) instanceof Rewindable);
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
}
