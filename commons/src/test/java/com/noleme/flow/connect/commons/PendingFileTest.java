package com.noleme.flow.connect.commons;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.Broken;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.io.output.Recipient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingFileTest
{
    private static final int LINES = 3_000;

    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void itemsOfAStreamWriteOneFile(Runner runner) throws Exception
    {
        var file = Flow.open(() -> new PendingFile(this.dir.resolve("new/all.gz"), GZIPOutputStream::new));
        var written = lines()
            .join(file, PendingFileTest::append)
            .accumulate(sizes -> sizes.stream().mapToLong(Long::longValue).sum())
        ;
        var size = written.collect();
        var path = file.waitFor(written).pipe(PendingFile::commit).collect();
        var output = runner.run(path, size);

        assertEquals(this.dir.resolve("new/all.gz"), output.get(path));
        assertEquals(List.of("all.gz"), FlowFileTest.names(this.dir.resolve("new")));
        try (var in = new GZIPInputStream(Files.newInputStream(output.get(path)))) {
            var content = new String(in.readAllBytes());
            assertEquals(content.length(), output.get(size));
            assertEquals(IntStream.range(0, LINES).mapToObj(PendingFileTest::line).sorted().toList(), content.lines().sorted().toList());
        }
    }

    @ParameterizedTest @EnumSource
    void aFailedRunLeavesThePreviousFile(Runner runner) throws Exception
    {
        var target = Files.writeString(this.dir.resolve("all"), "previous");
        var runs = new AtomicInteger();
        var file = Flow.open(() -> new PendingFile(target));
        var written = Flow.from(runs::incrementAndGet)
            .stream(_ -> new IterableGenerator<>(IntStream.range(0, 100).boxed().toList())).setMaxParallelism(8)
            .pipe(item -> {
                if (item == 50 && runs.get() == 1)
                    throw new IOException("refused");
                return line(item).getBytes();
            })
            .join(file, (line, out) -> out.appendLine(line))
            .accumulate(Collection::size)
        ;
        var path = file.waitFor(written).pipe(PendingFile::commit).collect();
        assertThrows(RunException.class, () -> runner.run(path));
        assertEquals("previous", Files.readString(target));
        assertEquals(List.of("all"), FlowFileTest.names(this.dir));

        assertEquals(100, Files.readAllLines(runner.run(path).get(path)).size());
        assertEquals(List.of("all"), FlowFileTest.names(this.dir));
    }

    @ParameterizedTest @EnumSource
    void readsWhatWasWritten(Runner runner) throws Exception
    {
        var file = Flow.open(() -> new PendingFile(this.dir.resolve("all")));
        var written = lines().join(file, (line, out) -> out.appendLine(line.getBytes())).accumulate(Collection::size);
        var read = file.waitFor(written).open(PendingFile::read).pipe(InputStream::readAllBytes).collect();

        assertEquals(LINES, new String(runner.run(read).get(read)).lines().distinct().count());
        assertEquals(List.of(), FlowFileTest.names(this.dir));
    }

    @Test
    void addsStreamsAndBytes() throws Exception
    {
        try (var file = new PendingFile(this.dir.resolve("all"))) {
            assertEquals(3, file.append("one".getBytes()));
            assertEquals(4, file.appendLine("two".getBytes()));
            assertEquals(5, file.append(new ByteArrayInputStream("three".getBytes())));
            assertEquals("onetwo\nthree", Files.readString(file.commit()));
        }
        assertEquals("onetwo\nthree", Files.readString(this.dir.resolve("all")));
    }

    /* The caller has nothing to close: the file has to close itself */
    @Test
    void whatWrapsTheFileFails() throws Exception
    {
        var wrapped = new AtomicReference<OutputStream>();
        var refused = new IOException("refused");
        assertSame(refused, assertThrows(IOException.class, () -> new PendingFile(this.dir.resolve("all"), out -> {
            wrapped.set(out);
            throw refused;
        })));
        assertEquals(List.of(), FlowFileTest.names(this.dir));
        /* It is closed: what is left in its buffer can't be written */
        wrapped.get().write(1);
        assertThrows(IOException.class, () -> wrapped.get().flush());
    }

    /* The flow goes on after the item that failed, but a part of it is in the file */
    @ParameterizedTest @EnumSource
    void aFileWithAPartMissingIsNotCommitted(Runner runner) throws Exception
    {
        var target = Files.writeString(this.dir.resolve("all"), "previous");
        assertEquals(
            "a part of " + target + " is missing: writing it failed halfway",
            assertThrows(RunException.class, () -> runner.run(this.appending(target, new Broken(10_000)))).getCause().getMessage()
        );
        assertEquals("previous", Files.readString(target));
        assertEquals(List.of("all"), FlowFileTest.names(this.dir));

        runner.run(this.appending(target, new ByteArrayInputStream("b".getBytes())));
        assertEquals(List.of("a", "b", "c"), Files.readString(target).chars().sorted().mapToObj(Character::toString).toList());
    }

    @Test
    void aFileWithAPartMissingIsNotRead() throws Exception
    {
        try (var file = new PendingFile(this.dir.resolve("all"))) {
            assertThrows(IOException.class, () -> file.append(new Broken(10_000)));
            file.append(new byte[10]);
            assertThrows(IOException.class, file::read);
        }
        assertEquals(List.of(), FlowFileTest.names(this.dir));
    }

    @ParameterizedTest @EnumSource
    void aFullDisk(Runner runner) throws Exception
    {
        var target = Files.writeString(this.dir.resolve("all"), "previous");
        var file = Flow.open(() -> new PendingFile(target, out -> new Full(out, 10_000)));
        var written = lines().join(file, (line, out) -> out.appendLine(line.getBytes())).accumulate(Collection::size);
        var failure = assertThrows(RunException.class, () -> runner.run(file.waitFor(written).pipe(PendingFile::commit)));
        assertEquals("no space left", failure.getCause().getMessage());
        assertEquals("previous", Files.readString(target));
        assertEquals(List.of("all"), FlowFileTest.names(this.dir));
    }

    /* What is held back only reaches the disk as the file is committed */
    @Test
    void aDiskThatIsFullAtTheEnd() throws Exception
    {
        var target = Files.writeString(this.dir.resolve("all"), "previous");
        try (var file = new PendingFile(target, out -> new BufferedOutputStream(new Full(out, 10)))) {
            file.append(new byte[100]);
            assertEquals("no space left", assertThrows(IOException.class, file::commit).getMessage());
            /* Trying again doesn't make it whole */
            assertThrows(IOException.class, file::commit);
            assertThrows(IOException.class, file::read);
        }
        assertEquals("previous", Files.readString(target));
        assertEquals(List.of("all"), FlowFileTest.names(this.dir));
    }

    /* A buffer would take it, and never write it */
    @Test
    void nothingIsAddedOnceItIsWritten() throws Exception
    {
        try (var committed = new PendingFile(this.dir.resolve("a"), BufferedOutputStream::new); var read = new PendingFile(this.dir.resolve("b"), BufferedOutputStream::new)) {
            committed.commit();
            read.read().close();
            var closed = new PendingFile(this.dir.resolve("c"), BufferedOutputStream::new);
            closed.close();
            for (var file : List.of(committed, read, closed))
            {
                assertThrows(IOException.class, () -> file.append(new byte[1]));
                assertThrows(IOException.class, () -> file.appendLine(new byte[1]));
                assertThrows(IOException.class, () -> file.append(new ByteArrayInputStream(new byte[1])));
            }
            /* What was refused isn't missing from the file */
            read.commit();
        }
        assertEquals(List.of("a", "b"), FlowFileTest.names(this.dir));
    }

    private Recipient<Path> appending(Path target, InputStream b)
    {
        var file = Flow.open(() -> new PendingFile(target));
        var written = Flow.stream(() -> new IterableGenerator<>(List.of(new ByteArrayInputStream("a".getBytes()), b, new ByteArrayInputStream("c".getBytes())))).setMaxParallelism(3)
            .join(file, (in, out) -> out.append(in)).nonFatal()
            .accumulate(Collection::size)
        ;
        return file.waitFor(written).pipe(PendingFile::commit).collect();
    }

    /* In each of the three ways, at the same time */
    private static long append(String line, PendingFile file) throws IOException
    {
        return switch (line.charAt(0) % 3)
        {
            case 0 -> file.appendLine(line.getBytes());
            case 1 -> file.append((line + "\n").getBytes());
            default -> file.append(new SequenceInputStream(new ByteArrayInputStream(line.getBytes()), new ByteArrayInputStream("\n".getBytes())));
        };
    }

    private static FlowOut<String> lines()
    {
        return Flow.stream(() -> new IterableGenerator<>(IntStream.range(0, LINES).boxed().toList())).setMaxParallelism(16)
            .pipe(PendingFileTest::line)
        ;
    }

    private static String line(int item)
    {
        return item + ":" + ("" + item % 10).repeat(300);
    }

    /* A disk with room for a number of bytes */
    private static final class Full extends FilterOutputStream
    {
        private int left;

        Full(OutputStream out, int room)
        {
            super(out);
            this.left = room;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException
        {
            int written = Math.min(this.left, length);
            this.out.write(bytes, offset, written);
            this.left -= written;
            /* It stays full: other items may still write to it */
            if (written < length)
                throw new IOException("no space left");
        }
    }
}
