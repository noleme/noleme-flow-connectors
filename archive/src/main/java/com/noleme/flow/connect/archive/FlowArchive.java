package com.noleme.flow.connect.archive;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.util.zip.CRC32;

/**
 * The files of an archive, streamed while it is read: it's never held as a whole.
 */
public final class FlowArchive
{
    private static final Logger logger = LoggerFactory.getLogger(FlowArchive.class);

    private FlowArchive() {}

    /**
     * Streams the files of a tar: {@code in.stream(FlowArchive.untar(maxSize))}. {@code FlowGzip.decompress} comes before, for a
     * {@code .tar.gz}. Links are left out, and logged. An archive that is cut or corrupt fails, after the files that came before.
     * A tar has no checksum of what its files hold, though: only a gzip around it tells.
     *
     * @param maxSize the most bytes that a file may have, as each one is held in memory. A bigger one fails
     */
    public static Transformer<InputStream, Generator<ArchivedFile>> untar(int maxSize)
    {
        return in -> new Files(new Tar(in), in, maxSize);
    }

    /**
     * Same as {@link #untar}, for a zip. It says too late which files are links: they are given as files that hold a path.
     */
    public static Transformer<InputStream, Generator<ArchivedFile>> unzip(int maxSize)
    {
        return in -> new Files(new Zip(in), in, maxSize);
    }

    /**
     * Gives a file once it's known to be whole: a zip may only tell its checksum after it.
     */
    private static final class Files implements Generator<ArchivedFile>, AutoCloseable
    {
        private final ArchiveInputStream<?> archive;
        private final InputStream source;
        private final int maxSize;
        private boolean isStarted;
        /* Null once there are no more */
        private ArchiveEntry next;

        Files(ArchiveInputStream<?> archive, InputStream source, int maxSize)
        {
            this.archive = archive;
            this.source = source;
            this.maxSize = maxSize;
        }

        @Override
        public Next<ArchivedFile> next() throws IOException
        {
            if (!this.isStarted)
                this.advance();
            if (this.next == null)
                return Next.end();

            var entry = this.next;
            var name = entry.getName().startsWith("./") ? entry.getName().substring(2) : entry.getName();
            if (entry.isDirectory() || isLink(entry))
            {
                this.advance();
                return Next.skip();
            }
            /* What an archive says of its sizes isn't to be trusted */
            var content = this.archive.readNBytes(this.maxSize);
            if (this.archive.read() != -1)
                throw new IOException(name + " has more than " + this.maxSize + " bytes");
            this.advance();
            if (entry instanceof ZipArchiveEntry file && file.getCrc() != checksum(content))
                throw new IOException(name + " is corrupt: its checksum isn't the one that the archive tells");
            return Next.item(new ArchivedFile(name, content));
        }

        private void advance() throws IOException
        {
            this.isStarted = true;
            this.next = this.archive.getNextEntry();
            /* What it comes from may have a checksum too, such as a gzip, which is only looked at once it's read to its end */
            if (this.next == null)
                this.source.transferTo(OutputStream.nullOutputStream());
        }

        private static boolean isLink(ArchiveEntry entry)
        {
            if (!(entry instanceof TarArchiveEntry file) || !file.isLink() && !file.isSymbolicLink())
                return false;
            logger.warn("{} is left out: it's a link to {}", file.getName(), file.getLinkName());
            return true;
        }

        private static long checksum(byte[] content)
        {
            var checksum = new CRC32();
            checksum.update(content);
            return checksum.getValue();
        }

        @Override
        public void close() throws IOException
        {
            this.archive.close();
        }
    }

    private static IOException cut()
    {
        return new IOException("the archive is cut: it stops before its end");
    }

    /**
     * {@link TarArchiveInputStream} takes a stream that stops between two files for the end of the archive, which is an empty
     * record. It doesn't look at the checksum of the names and sizes either.
     */
    private static final class Tar extends TarArchiveInputStream
    {
        private boolean isOver;

        Tar(InputStream in)
        {
            super(in);
        }

        @Override
        public TarArchiveEntry getNextEntry() throws IOException
        {
            var entry = super.getNextEntry();
            if (entry == null && !this.isOver)
                throw cut();
            if (entry != null && !entry.isCheckSumOK())
                throw new IOException("the archive is corrupt, or isn't a tar: what it says of a file doesn't have the right checksum");
            return entry;
        }

        @Override
        protected boolean isEOFRecord(byte[] record)
        {
            boolean isEnd = super.isEOFRecord(record);
            this.isOver |= isEnd && record != null;
            return isEnd;
        }
    }

    /**
     * {@link ZipArchiveInputStream} takes a stream that stops between two files for the end as well. A zip tells where it ends, so
     * nothing asks for more than there is.
     */
    private static final class Zip extends ZipArchiveInputStream
    {
        /* As much as it gives back at once */
        private static final int BUFFER_SIZE = 512;

        Zip(InputStream in)
        {
            super(in);
            this.in = new PushbackInputStream(in, BUFFER_SIZE)
            {
                @Override
                public int read() throws IOException
                {
                    return checked(super.read());
                }

                @Override
                public int read(byte[] bytes, int offset, int length) throws IOException
                {
                    return checked(super.read(bytes, offset, length));
                }

                private static int checked(int read) throws IOException
                {
                    if (read < 0)
                        throw cut();
                    return read;
                }
            };
        }
    }
}
