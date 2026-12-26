package com.noleme.flow.connect.commons;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;
import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Chunks;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextChunksTest
{
    private final Opened opened = new Opened();

    /* What a line may hold, and how it may end */
    private static final List<String> PIECES = List.of("a", "é", "日本", "😀", "x".repeat(40), "\n", "\r\n", "\r", "");

    @Test
    void cutsAfterALineBreak() throws Exception
    {
        assertEquals("[ab|cd|][ef|] end", cut("ab\ncd\nef\n", 7));
        assertEquals("[ab|cd|][ef|] end", cut("ab\ncd\nef\n", 6));
        /* The start of a line that the first one leaves comes on top of the size of the next */
        assertEquals("[ab|][cd|ef|] end", cut("ab\ncd\nef\n", 5));
        assertEquals("[ab|][cd|][ef|] end", cut("ab\ncd\nef\n", 3));
        assertEquals("[ab|][cd] end", cut("ab\ncd", 4));
        assertEquals("[a^|][b^|] end", cut("a\r\nb\r\n", 3));
        assertEquals("[|][|] end", cut("\n\n", 1));
    }

    @Test
    void aLineLongerThanAChunkStaysWhole() throws Exception
    {
        assertEquals("[a|][" + "b".repeat(100) + "|c] end", cut("a\n" + "b".repeat(100) + "\nc", 3));
        /* More is read at a time once a line is long, so what follows it may come along */
        assertEquals("[a|][" + "b".repeat(100) + "|ccc|][" + "d".repeat(100) + "|] end", cut("a\n" + "b".repeat(100) + "\nccc\n" + "d".repeat(100) + "\n", 3));
        assertEquals("[" + "b".repeat(100) + "] end", cut("b".repeat(100), 3));
    }

    /* 1 MB without a line break: 500 times as much if it's copied each time that something is read */
    @Test
    void aVeryLongLineIsntCopiedOverAndOver() throws Exception
    {
        int length = 1_024 * 1_024;
        var in = new Copied(length);
        assertEquals(length, ((Next.Item<InputStream>) new TextChunks(in, 1_024).next()).value().available());
        assertTrue(in.copied < 2 * length, () -> in.copied + " bytes were copied");
    }

    /* As a network gives it: a few bytes at a time */
    @Test
    void aSourceMayGiveLessThanAChunkAtATime() throws Exception
    {
        var chunks = new TextChunks(Chunks.of("a".getBytes(), "b\nc".getBytes(), "d".getBytes(), "\ne".getBytes()), 6);
        assertEquals("ab\ncd\n", new String(((Next.Item<InputStream>) chunks.next()).value().readAllBytes()));
        assertEquals("e", new String(((Next.Item<InputStream>) chunks.next()).value().readAllBytes()));
        assertInstanceOf(Next.End.class, chunks.next());
        assertThrows(IOException.class, () -> new TextChunks(new Chunks(List.of("a\nb".getBytes()), true), 6).next());
    }

    /* Cut in the middle of an array: refused, rather than read in part */
    @ParameterizedTest @EnumSource
    void aJsonArrayFails(Runner runner)
    {
        var array = "[\n{\"id\":1},\n{\"id\":2},\n{\"id\":3}\n]";
        var failure = assertThrows(RunException.class, () -> this.read(runner, array, in -> new TextChunks(in, 12), FlowJson.parseAll(Row.class)));
        assertInstanceOf(JsonProcessingException.class, failure.getCause());
    }

    @Test
    void anEmptyTextHasNoChunk() throws Exception
    {
        assertEquals(" end", cut("", 3));
    }

    @ParameterizedTest @EnumSource
    void holdsTheWholeTextInOrder(Runner runner) throws Exception
    {
        var random = new Random(7);
        for (int i = 0; i < 200; i++)
        {
            int size = 1 + random.nextInt(i % 2 == 0 ? 10 : 200);
            var text = random.ints(random.nextInt(300), 0, PIECES.size())
                .mapToObj(PIECES::get)
                .collect(Collectors.joining())
            ;
            var chunks = this.read(runner, text, in -> new TextChunks(in, size), in -> new String(in.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(text, String.join("", chunks), () -> "in chunks of " + size);
            assertEquals(text.lines().toList(), chunks.stream().flatMap(String::lines).toList(), () -> "in chunks of " + size);
        }
        assertEquals(0, this.opened.stillOpen());
    }

    /* 1 GB, of which the first chunk is all that is asked for */
    @Test
    void readsAsItGoes() throws Exception
    {
        var in = new Chunks(Collections.nCopies(100_000, "0123456789\n".repeat(1_000).getBytes()), false);
        assertInstanceOf(Next.Item.class, FlowText.chunks().transform(in).next());
        assertTrue(in.given() < 200, () -> in.given() + " pieces were read");
    }

    @ParameterizedTest @EnumSource
    void eachChunkStartsWithTheHeader(Runner runner) throws Exception
    {
        var csv = "id,note\n" + IntStream.range(0, 500).mapToObj(i -> i + ",\"note, " + i + "\"\n").collect(Collectors.joining());
        var rows = this.read(runner, csv, in -> FlowText.withHeader(in, 100), FlowJson.<Row>parseAll(csv()));
        assertTrue(rows.size() > 50);
        assertEquals(IntStream.range(0, 500).mapToObj(i -> new Row(i, "note, " + i)).toList(), rows.stream().flatMap(List::stream).toList());
        assertEquals(List.of(), this.read(runner, "id,note\n", in -> FlowText.withHeader(in, 100), FlowJson.<Row>parseAll(csv())));
    }

    /* Both the chunk that ends within a value and the next one are refused, and either may be first */
    @ParameterizedTest @EnumSource
    void aLineBreakWithinAValueFails(Runner runner)
    {
        var failure = assertThrows(RunException.class, () -> this.read(runner, "id,note\n1,\"a\nb\"\n2,c\n", in -> FlowText.withHeader(in, 6), FlowJson.<Row>parseAll(csv())));
        assertInstanceOf(JsonProcessingException.class, failure.getCause());
        assertEquals(0, this.opened.stillOpen());
    }

    private <O> List<O> read(Runner runner, String text, Transformer<InputStream, Generator<InputStream>> cut, Transformer<InputStream, O> step) throws RunException
    {
        var all = Flow.from(() -> text.getBytes(StandardCharsets.UTF_8))
            .open(this.opened.counting(ByteArrayInputStream::new))
            .stream(cut).setMaxParallelism(4)
            .pipe(step)
            .accumulate((Collection<O> read) -> List.copyOf(read))
            .collect()
        ;
        return runner.run(all).get(all);
    }

    /**
     * @return the chunks, with | for a line feed and ^ for a carriage return
     */
    private static String cut(String text, int size) throws Exception
    {
        var chunks = new TextChunks(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), size);
        var cut = new StringBuilder();
        while (chunks.next() instanceof Next.Item<InputStream>(var chunk, _))
            cut.append('[').append(new String(chunk.readAllBytes(), StandardCharsets.UTF_8)).append(']');
        assertInstanceOf(Next.End.class, chunks.next());
        return cut.append(" end").toString().replace('\n', '|').replace('\r', '^');
    }

    private static ObjectReader csv()
    {
        return new CsvMapper().readerFor(Row.class).with(CsvSchema.emptySchema().withHeader());
    }

    private record Row(int id, String note) {}

    /**
     * Counts what was already in each new array that it's read into: that was copied from the one before.
     */
    private static final class Copied extends ByteArrayInputStream
    {
        private byte[] last;
        private long copied;

        private Copied(int length)
        {
            super(new byte[length]);
        }

        @Override
        public synchronized int read(byte[] bytes, int offset, int length)
        {
            if (bytes != this.last)
                this.copied += offset;
            this.last = bytes;
            return super.read(bytes, offset, length);
        }
    }
}
