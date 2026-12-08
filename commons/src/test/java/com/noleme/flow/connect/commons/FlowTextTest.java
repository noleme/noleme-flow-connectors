package com.noleme.flow.connect.commons;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Chunks;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowTextTest
{
    private final Opened opened = new Opened();

    @ParameterizedTest @EnumSource
    void lines(Runner runner) throws Exception
    {
        assertEquals(List.of("é", "", "b"), this.lines(runner, "é\n\nb".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
        assertEquals(List.of("a", "b"), this.lines(runner, "a\r\nb\n".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
        assertEquals(List.of("é"), this.lines(runner, "é".getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.ISO_8859_1));
        assertEquals(List.of(), this.lines(runner, new byte[0], StandardCharsets.UTF_8));
        assertEquals(4, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void anotherCharsetFails(Runner runner)
    {
        for (var text : List.of("a\né\nb", "a\né"))
        {
            var failure = assertThrows(RunException.class, () -> this.lines(runner, text.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8));
            assertInstanceOf(MalformedInputException.class, failure.getCause());
        }
        assertEquals(0, this.opened.stillOpen());
    }

    /* 1 GB, of which the first line is all that is asked for */
    @Test
    void readsAsItGoes() throws Exception
    {
        var in = new Chunks(Collections.nCopies(100_000, "0123456789\n".repeat(1_000).getBytes()), false);
        assertInstanceOf(Next.Item.class, FlowText.lines().transform(in).next());
        assertTrue(in.given() < 10, () -> in.given() + " chunks were read");
    }

    private List<String> lines(Runner runner, byte[] text, Charset charset) throws RunException
    {
        var lines = Flow.from(() -> text)
            .open(this.opened.counting(ByteArrayInputStream::new))
            .stream(FlowText.lines(charset)).setMaxParallelism(4)
            .accumulate((Collection<String> all) -> List.copyOf(all))
            .collect()
        ;
        return runner.run(lines).get(lines);
    }
}
