package com.noleme.flow.connect.commons;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Text, whatever the bytes come from.
 */
public final class FlowText
{
    private FlowText() {}

    /**
     * Streams the lines of a UTF-8 text.
     */
    public static Transformer<InputStream, Generator<String>> lines()
    {
        return lines(StandardCharsets.UTF_8);
    }

    /**
     * Streams the lines of a text. What isn't in that charset fails the run, instead of giving replacement characters.
     */
    public static Transformer<InputStream, Generator<String>> lines(Charset charset)
    {
        return in -> {
            var reader = new BufferedReader(new InputStreamReader(in, charset.newDecoder()));
            return () -> {
                var line = reader.readLine();
                return line == null ? Next.end() : Next.item(line);
            };
        };
    }

    /**
     * Streams a large text in chunks of whole lines, about 1 MiB each, for steps that handle many lines at a time:
     * {@code in.stream(FlowText.chunks()).setMaxParallelism(8)}. Each chunk is in memory, and reads as a small file of its own.
     * <p>
     * It cuts after a line break, wherever that is: a CSV with line breaks in its values can't be cut, nor can UTF-16, nor JSON
     * that doesn't have one value per line, such as an array. A CSV whose first line names its columns needs
     * {@link #chunksWithHeader()}: here, only the first chunk has that line.
     */
    public static Transformer<InputStream, Generator<InputStream>> chunks()
    {
        return chunks(TextProperties.DEFAULT);
    }

    /** Same as {@link #chunks()}, with properties of your own, such as the size of the chunks. */
    public static Transformer<InputStream, Generator<InputStream>> chunks(TextProperties properties)
    {
        return in -> new TextChunks(in, properties.chunkSize());
    }

    /**
     * Same as {@link #chunks()}, for a text whose first line names its columns: each chunk starts with that line.
     */
    public static Transformer<InputStream, Generator<InputStream>> chunksWithHeader()
    {
        return chunksWithHeader(TextProperties.DEFAULT);
    }

    /** Same as {@link #chunksWithHeader()}, with properties of your own, such as the size of the chunks. */
    public static Transformer<InputStream, Generator<InputStream>> chunksWithHeader(TextProperties properties)
    {
        return in -> withHeader(in, properties.chunkSize());
    }

    static Generator<InputStream> withHeader(InputStream in, int size) throws IOException
    {
        var header = firstLine(in);
        var chunks = new TextChunks(in, size);
        return () -> chunks.next() instanceof Next.Item<InputStream>(var chunk, _)
            ? Next.item(new SequenceInputStream(new ByteArrayInputStream(header), chunk))
            : Next.end()
        ;
    }

    private static byte[] firstLine(InputStream in) throws IOException
    {
        var line = new ByteArrayOutputStream();
        for (int next = in.read(); next >= 0; next = in.read())
        {
            line.write(next);
            if (next == '\n')
                break;
        }
        return line.toByteArray();
    }
}
