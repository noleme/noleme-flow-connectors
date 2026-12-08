package com.noleme.flow.connect.commons;

import com.noleme.flow.actor.transformer.Transformer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Gzip, whatever the bytes come from.
 */
public final class FlowGzip
{
    private FlowGzip() {}

    /**
     * Decompresses an open stream, as it is read: {@code in.open(FlowGzip.decompress())}. It may hold several gzips one after
     * the other, as logs often do. {@link GZIPInputStream} may only read the first of them from a network.
     */
    public static Transformer<InputStream, InputStream> decompress()
    {
        return in -> new Decompressed(new Compressed(in));
    }

    public static Transformer<byte[], byte[]> compress()
    {
        return content -> {
            var compressed = new ByteArrayOutputStream();
            try (var out = new GZIPOutputStream(compressed)) {
                out.write(content);
            }
            return compressed.toByteArray();
        };
    }

    /**
     * {@link GZIPInputStream} takes a connection that drops between two gzips for the end of the last one.
     */
    private static final class Decompressed extends GZIPInputStream
    {
        private final Compressed source;

        Decompressed(Compressed source) throws IOException
        {
            super(source);
            this.source = source;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException
        {
            int read = super.read(bytes, offset, length);
            if (read < 0 && this.source.failure.isPresent())
                throw this.source.failure.get();
            return read;
        }
    }

    /**
     * Some JDKs, 27 for one, stop after a gzip if nothing is available at that time: over a network, that isn't the end.
     */
    private static final class Compressed extends PushbackInputStream
    {
        private Optional<IOException> failure = Optional.empty();

        Compressed(InputStream in)
        {
            super(in);
        }

        @Override
        public int available() throws IOException
        {
            int next = this.read();
            if (next < 0)
                return 0;
            this.unread(next);
            return 1;
        }

        @Override
        public int read() throws IOException
        {
            try {
                return super.read();
            }
            catch (IOException e) {
                this.failure = Optional.of(e);
                throw e;
            }
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException
        {
            try {
                return super.read(bytes, offset, length);
            }
            catch (IOException e) {
                this.failure = Optional.of(e);
                throw e;
            }
        }
    }
}
