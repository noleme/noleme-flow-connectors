package com.noleme.flow.connect.archive;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static com.noleme.flow.connect.archive.Archives.file;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowArchiveTest
{
    /* One is empty, one is larger than the buffers, and one has a name that doesn't fit in the header of a tar */
    private static final List<ArchivedFile> FILES = List.of(
        file("a.txt", "one"),
        file("2026/12/é b.txt", "two"),
        file("empty", ""),
        file("large", IntStream.range(0, 20_000).mapToObj(i -> i + ",").reduce("", String::concat)),
        file("n".repeat(150), "long"),
        file("../../etc/passwd", "three")
    );
    private static final int MAX_SIZE = 200_000;

    private enum Format
    {
        TAR(FlowArchive.untar(MAX_SIZE)),
        ZIP(FlowArchive.unzip(MAX_SIZE)),
        STORED_ZIP(FlowArchive.unzip(MAX_SIZE)),
        ;

        final Transformer<InputStream, Generator<ArchivedFile>> reader;

        Format(Transformer<InputStream, Generator<ArchivedFile>> reader)
        {
            this.reader = reader;
        }

        byte[] of(List<ArchivedFile> files) throws IOException
        {
            return switch (this)
            {
                case TAR -> Archives.tar(files);
                case ZIP -> Archives.zip(files);
                case STORED_ZIP -> Archives.storedZip(files);
            };
        }
    }

    @ParameterizedTest @EnumSource
    void readsATar(Runner runner) throws Exception
    {
        this.reads(runner, Format.TAR);
    }

    @ParameterizedTest @EnumSource
    void readsAZip(Runner runner) throws Exception
    {
        this.reads(runner, Format.ZIP);
    }

    @ParameterizedTest @EnumSource
    void readsAStoredZip(Runner runner) throws Exception
    {
        this.reads(runner, Format.STORED_ZIP);
    }

    private void reads(Runner runner, Format format) throws Exception
    {
        var archive = new AtomicReference<byte[]>();
        var opened = new Opened();
        var files = Flow.from(archive::get)
            .open(opened.counting(ByteArrayInputStream::new))
            .stream(format.reader).setMaxParallelism(4)
            .accumulate()
            .collect()
        ;
        var whole = format.of(FILES);
        archive.set(Arrays.copyOf(whole, whole.length / 2));
        assertThrows(RunException.class, () -> runner.run(files));
        assertEquals(0, opened.stillOpen());
        for (var expected : List.of(FILES, List.<ArchivedFile>of()))
        {
            archive.set(format.of(expected));
            assertEquals(contents(expected), contents(runner.run(files).get(files)));
        }
        assertEquals(3, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    /* Wherever it's cut: a stream that stops between two files looks the same as one that is over */
    @ParameterizedTest @EnumSource
    void anArchiveThatIsCut(Format format) throws Exception
    {
        var files = List.of(file("a", "one"), file("b", "two".repeat(300)), file("c", ""));
        var archive = format == Format.TAR ? Archives.tar(files, 512) : format.of(files);
        /* The end of a tar is an empty record, and a second one that nothing depends on */
        int end = format == Format.TAR ? archive.length - 512 : archive.length;
        for (int length = 0; length < end; length++)
        {
            var given = new ArrayList<ArchivedFile>();
            var cut = new ByteArrayInputStream(archive, 0, length);
            assertThrows(IOException.class, () -> read(format.reader.transform(cut), given), "cut at " + length + " of " + archive.length);
            assertEquals(contents(files.subList(0, given.size())), contents(given));
        }
        var given = new ArrayList<ArchivedFile>();
        read(format.reader.transform(new ByteArrayInputStream(archive, 0, end)), given);
        assertEquals(contents(files), contents(given));
    }

    /* A zip has a checksum for each file: one that is corrupt isn't given */
    @Test
    void aZipThatIsCorrupt() throws Exception
    {
        var files = List.of(file("a", "one".repeat(100)), file("b", "two".repeat(100)));
        for (var format : List.of(Format.ZIP, Format.STORED_ZIP))
        {
            var archive = format.of(files);
            /* After the name of the first file, and in what it holds */
            for (int i = 40; i < 60; i++)
            {
                var given = new ArrayList<ArchivedFile>();
                if (isWhole(format.reader, corrupt(archive, i), given))
                    assertEquals(files.size(), given.size());
                assertEquals(contents(files.subList(0, given.size())), contents(given));
            }
        }
    }

    /* What is around a tar may have one, which is read after all of its files: the run fails, and doesn't get the last one */
    @Test
    void aTarThatIsCorrupt() throws Exception
    {
        var files = List.of(file("a", "one".repeat(100)), file("b", "two".repeat(100)));
        var archive = FlowGzip.compress().transform(Archives.tar(files));
        for (int i = 10; i < archive.length; i++)
        {
            var given = new ArrayList<ArchivedFile>();
            if (isWhole(in -> FlowArchive.untar(MAX_SIZE).transform(FlowGzip.decompress().transform(in)), corrupt(archive, i), given))
                assertEquals(contents(files), contents(given));
            else
                assertTrue(given.size() < files.size());
        }
        /* It has one for the names and the sizes */
        assertFalse(isWhole(FlowArchive.untar(MAX_SIZE), corrupt(Archives.tar(files), 0), new ArrayList<>()));
    }

    private static byte[] corrupt(byte[] archive, int at)
    {
        var corrupt = archive.clone();
        corrupt[at] ^= 1;
        return corrupt;
    }

    private static boolean isWhole(Transformer<InputStream, Generator<ArchivedFile>> reader, byte[] archive, List<ArchivedFile> given)
    {
        try {
            read(reader.transform(new ByteArrayInputStream(archive)), given);
            return true;
        }
        catch (Exception _) {
            return false;
        }
    }

    @ParameterizedTest @EnumSource
    void aFileOverTheLimit(Format format) throws Exception
    {
        var files = List.of(file("fits", "x".repeat(MAX_SIZE)), file("doesn't", "x".repeat(MAX_SIZE + 1)));
        var given = new ArrayList<ArchivedFile>();
        var failure = assertThrows(IOException.class, () -> read(format.reader.transform(new ByteArrayInputStream(format.of(files))), given));
        assertEquals("doesn't has more than 200000 bytes", failure.getMessage());
        assertEquals(contents(files.subList(0, 1)), contents(given));
    }

    /* The page of an error, say */
    @ParameterizedTest @EnumSource
    void whatIsntAnArchive(Format format)
    {
        for (var other : List.of(new byte[0], "<html>not found</html>".repeat(100).getBytes()))
            assertThrows(IOException.class, () -> read(format.reader.transform(new ByteArrayInputStream(other)), new ArrayList<>()));
    }

    /* As "tar -C dir ." writes them */
    @Test
    void directoriesAndLinksArentFiles() throws Exception
    {
        var out = new ByteArrayOutputStream();
        try (var tar = new TarArchiveOutputStream(out)) {
            tar.putArchiveEntry(new TarArchiveEntry("./"));
            tar.closeArchiveEntry();
            tar.putArchiveEntry(new TarArchiveEntry("./sub/"));
            tar.closeArchiveEntry();
            for (byte type : new byte[] {TarConstants.LF_SYMLINK, TarConstants.LF_LINK})
            {
                var link = new TarArchiveEntry("./link", type);
                link.setLinkName("a");
                tar.putArchiveEntry(link);
                tar.closeArchiveEntry();
            }
            var file = new TarArchiveEntry("./sub/a");
            file.setSize(1);
            tar.putArchiveEntry(file);
            tar.write('x');
            tar.closeArchiveEntry();
        }
        var given = new ArrayList<ArchivedFile>();
        read(FlowArchive.untar(MAX_SIZE).transform(new ByteArrayInputStream(out.toByteArray())), given);
        assertEquals(List.of("sub/a: x"), contents(given));
    }

    /* A zip holds memory out of the heap until then. The runtime closes it once its stream is over */
    @ParameterizedTest @EnumSource
    void closes(Format format) throws Exception
    {
        var opened = new Opened();
        var files = format.reader.transform(opened.<byte[]>counting(ByteArrayInputStream::new).transform(format.of(FILES)));
        ((AutoCloseable) files).close();
        assertEquals(0, opened.stillOpen());
    }

    private static void read(Generator<ArchivedFile> files, List<ArchivedFile> given) throws Exception
    {
        try (var _ = (AutoCloseable) files) {
            for (var next = files.next(); !(next instanceof Next.End); next = files.next())
            {
                if (next instanceof Next.Item<ArchivedFile>(var file, _))
                    given.add(file);
            }
        }
    }

    private static List<String> contents(Collection<ArchivedFile> files)
    {
        return files.stream().map(file -> file.name() + ": " + new String(file.content())).toList();
    }
}
