package com.noleme.flow.connect.commons;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Chunks;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowGzipTest
{
    @ParameterizedTest @EnumSource
    void compressesAndDecompresses(Runner runner) throws Exception
    {
        var opened = new Opened();
        var content = "content".repeat(10_000).getBytes();
        var compressed = Flow.from(() -> content).pipe(FlowGzip.compress());
        var decompressed = compressed
            .<InputStream>open(ByteArrayInputStream::new)
            .open(opened.counting(FlowGzip.decompress()))
            .pipe(InputStream::readAllBytes)
            .collect()
        ;
        var size = compressed.pipe(bytes -> bytes.length).collect();
        var output = runner.run(decompressed, size);
        assertArrayEquals(content, output.get(decompressed));
        assertTrue(output.get(size) < 1_000);
        assertEquals(1, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    /* They are cut at each place in turn: at the boundary, nothing tells that there is more */
    @Test
    void severalGzipsOverANetwork() throws Exception
    {
        var gzips = concat(gzip("one "), gzip("two "), gzip("three"));
        for (int cut = 0; cut <= gzips.length; cut++)
        {
            var in = FlowGzip.decompress().transform(Chunks.of(Arrays.copyOf(gzips, cut), Arrays.copyOfRange(gzips, cut, gzips.length)));
            assertEquals("one two three", new String(in.readAllBytes()), "cut at " + cut);
        }
        assertEquals("one two three", new String(FlowGzip.decompress().transform(new ByteArrayInputStream(gzips)).readAllBytes()));
    }

    /* Wherever the connection drops, what was read isn't taken for the whole */
    @Test
    void aConnectionThatDrops() throws Exception
    {
        var gzips = concat(gzip("one "), gzip("two"));
        for (int cut = 0; cut <= gzips.length; cut++)
        {
            var sent = Arrays.copyOf(gzips, cut);
            var bytes = IntStream.range(0, cut).mapToObj(i -> new byte[]{sent[i]}).toList();
            /* At once, or byte by byte: what is read ahead isn't the same */
            for (var in : List.of(new Chunks(List.of(sent), true), new Chunks(bytes, true)))
                assertEquals("dropped", assertThrows(IOException.class, () -> FlowGzip.decompress().transform(in).readAllBytes(), "cut at " + sent.length).getMessage());
        }
    }

    @ParameterizedTest @EnumSource
    void whatIsNotAWholeGzip(Runner runner)
    {
        assertInstanceOf(ZipException.class, this.failure(runner, "not a gzip".getBytes()));
        assertInstanceOf(EOFException.class, this.failure(runner, new byte[0]));
        assertInstanceOf(EOFException.class, this.failure(runner, Arrays.copyOf(gzip("content"), 15)));
        var corrupt = gzip("content");
        corrupt[corrupt.length - 6]++;
        assertInstanceOf(ZipException.class, this.failure(runner, corrupt));
    }

    @Test
    void readsAsItGoes() throws Exception
    {
        var in = new Chunks(Collections.nCopies(100_000, gzip("0123456789".repeat(100))), false);
        assertEquals("0123456789", new String(FlowGzip.decompress().transform(in).readNBytes(10)));
        assertTrue(in.given() < 100, () -> in.given() + " chunks were read");
    }

    /* The JDK reads what this compresses */
    @Test
    void isPlainGzip() throws Exception
    {
        assertEquals("content", new String(new GZIPInputStream(new ByteArrayInputStream(gzip("content"))).readAllBytes()));
    }

    private Throwable failure(Runner runner, byte[] gzip)
    {
        var opened = new Opened();
        var content = Flow.from(() -> gzip)
            .open(opened.counting(ByteArrayInputStream::new))
            .open(FlowGzip.decompress())
            .pipe(InputStream::readAllBytes)
        ;
        var failure = assertThrows(RunException.class, () -> runner.run(content));
        assertEquals(1, opened.total());
        assertEquals(0, opened.stillOpen());
        return failure.getCause();
    }

    private static byte[] gzip(String content)
    {
        try {
            return FlowGzip.compress().transform(content.getBytes());
        }
        catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] concat(byte[]... parts)
    {
        var whole = new ByteArrayOutputStream();
        for (var part : parts)
            whole.writeBytes(part);
        return whole.toByteArray();
    }
}
