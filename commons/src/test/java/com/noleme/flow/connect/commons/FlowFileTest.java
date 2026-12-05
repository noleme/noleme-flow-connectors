package com.noleme.flow.connect.commons;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.Broken;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.SequenceInputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowFileTest
{
    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void writesBytes(Runner runner) throws Exception
    {
        var target = this.dir.resolve("a/new/directory/file");
        for (var content : List.of("first", "second"))
        {
            var written = Flow.from(content::getBytes).join(Flow.from(() -> target), FlowFile.write()).collect();
            assertEquals(target, runner.run(written).get(written));
            assertEquals(content, Files.readString(target));
        }
        assertEquals(List.of("file"), names(target.getParent()));
    }

    @ParameterizedTest @EnumSource
    void writesAStream(Runner runner) throws Exception
    {
        var opened = new Opened();
        var target = this.dir.resolve("file");
        var written = Flow.from(() -> new byte[3_000_000]).open(opened.counting(ByteArrayInputStream::new))
            .join(Flow.from(() -> target), FlowFile.writeStream())
            .collect()
        ;
        assertEquals(target, runner.run(written).get(written));
        assertEquals(3_000_000, Files.size(target));
        assertEquals(List.of("file"), names(this.dir));
        assertEquals(1, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void aStreamThatDropsLeavesThePreviousFile(Runner runner) throws Exception
    {
        var opened = new Opened();
        var target = Files.writeString(this.dir.resolve("file"), "previous");
        var runs = new AtomicInteger();
        var written = Flow.from(runs::incrementAndGet)
            .open(opened.counting(run -> run == 1 ? new Broken(100_000) : new ByteArrayInputStream("new".getBytes())))
            .join(Flow.from(() -> target), FlowFile.writeStream())
        ;
        assertThrows(RunException.class, () -> runner.run(written));
        assertEquals("previous", Files.readString(target));
        assertEquals(List.of("file"), names(this.dir));

        runner.run(written);
        assertEquals("new", Files.readString(target));
        assertEquals(List.of("file"), names(this.dir));
        assertEquals(2, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void aDirectoryThatIsReadOnly(Runner runner) throws Exception
    {
        var target = Files.writeString(this.dir.resolve("file"), "previous");
        var written = Flow.from("new"::getBytes).join(Flow.from(() -> target), FlowFile.write());

        assertTrue(this.dir.toFile().setWritable(false));
        var failure = assertThrows(RunException.class, () -> runner.run(written));
        assertTrue(this.dir.toFile().setWritable(true));
        assertInstanceOf(AccessDeniedException.class, failure.getCause());
        assertEquals("previous", Files.readString(target));

        runner.run(written);
        assertEquals("new", Files.readString(target));
        assertEquals(List.of("file"), names(this.dir));
    }

    /* The other items are halfway through their files when one fails: the run interrupts them */
    @ParameterizedTest @EnumSource(names = {"PARALLEL", "SHUFFLED"})
    void anInterruptedRunLeavesNothing(Runner runner) throws Exception
    {
        var opened = new Opened();
        var runs = new AtomicInteger();
        var halfway = new CountDownLatch(3);
        var run = Flow.from(runs::incrementAndGet);
        var items = run.stream(_ -> new IterableGenerator<>(List.of(0, 1, 2, 3))).setMaxParallelism(4);
        var targets = items.pipe(item -> this.dir.resolve("file" + item));
        var written = items
            .open(opened.counting(item -> {
                if (runs.get() > 1)
                    return new ByteArrayInputStream("whole".getBytes());
                if (item > 0)
                    return new SequenceInputStream(new ByteArrayInputStream(new byte[100]), new Endless(halfway));
                halfway.await();
                throw new IOException("refused");
            }))
            .join(targets, FlowFile.writeStream())
            .accumulate()
            .collect()
        ;
        assertEquals("refused", assertThrows(RunException.class, () -> runner.run(written)).getCause().getMessage());
        assertEquals(List.of(), names(this.dir));
        assertEquals(3, opened.total());
        assertEquals(0, opened.stillOpen());

        assertEquals(4, runner.run(written).get(written).size());
        assertEquals(List.of("file0", "file1", "file2", "file3"), names(this.dir));
        assertEquals("whole", Files.readString(this.dir.resolve("file3")));
        assertEquals(0, opened.stillOpen());
    }

    /* Whichever comes last, the file is one of them, and whole */
    @ParameterizedTest @EnumSource
    void itemsThatWriteTheSameFile(Runner runner) throws Exception
    {
        var target = this.dir.resolve("file");
        var written = Flow.stream(() -> new IterableGenerator<>(IntStream.range(0, 200).boxed().toList())).setMaxParallelism(16)
            .pipe(item -> ("" + (char) ('a' + item % 26)).repeat(50_000).getBytes())
            .join(Flow.from(() -> target), FlowFile.write())
        ;
        runner.run(written);
        var content = Files.readString(target);
        assertEquals(50_000, content.length());
        assertEquals(1, content.chars().distinct().count());
        assertEquals(List.of("file"), names(this.dir));
    }

    @Test
    void namesWithinADirectory() throws Exception
    {
        assertEquals(this.dir.resolve("b"), FlowFile.within(this.dir).transform("a/../b"));
        assertEquals(this.dir.resolve("..b/c"), FlowFile.within(this.dir).transform("..b/c"));
        assertEquals(Path.of("out/b"), FlowFile.within(Path.of("out")).transform("b"));
        assertEquals(Path.of("../out/b"), FlowFile.within(Path.of("../out")).transform("b"));
        assertEquals(Path.of("b"), FlowFile.within(Path.of("")).transform("b"));
    }

    @ParameterizedTest @ValueSource(strings = {"../x", "a/../../x", "/etc/x", "..", "", ".", "a/..", "a/"})
    void namesThatLeadOutAreRefused(String name)
    {
        for (var directory : List.of(this.dir, Path.of("out"), Path.of("../out"), Path.of("")))
        {
            var failure = assertThrows(IOException.class, () -> FlowFile.within(directory).transform(name));
            assertEquals("'" + name + "' isn't the name of a file within " + directory, failure.getMessage());
        }
        /* A directory whose name starts the same */
        assertThrows(IOException.class, () -> FlowFile.within(this.dir).transform("../" + this.dir.getFileName() + "2/x"));
    }

    @ParameterizedTest @EnumSource
    void lists(Runner runner) throws Exception
    {
        this.tree("b.csv", "a.csv", "c.txt", "sub/d.csv", "sub/sub/e.csv");
        Files.createDirectory(this.dir.resolve("directory.csv"));

        assertEquals(List.of("a.csv", "b.csv"), this.list(runner, "*.csv", this.dir));
        assertEquals(List.of("a.csv", "b.csv", "sub/d.csv", "sub/sub/e.csv"), this.list(runner, "**.csv", this.dir));
        assertEquals(List.of("sub/d.csv", "sub/sub/e.csv"), this.list(runner, "**/*.csv", this.dir));
        assertEquals(List.of("sub/d.csv"), this.list(runner, "sub/*.csv", this.dir));
        assertEquals(List.of("a.csv", "sub/sub/e.csv"), this.list(runner, "{a,sub/sub/*}.csv", this.dir));
        assertEquals(List.of(), this.list(runner, "*.json", this.dir));
    }

    @Test
    void listsWhatALinkLeadsTo() throws Exception
    {
        this.tree("real/a", "real/sub/b");
        var link = Files.createSymbolicLink(this.dir.resolve("link"), this.dir.resolve("real"));
        assertEquals(List.of(link.resolve("a"), link.resolve("sub/b")), FlowFile.list("**").transform(link));

        Files.createSymbolicLink(this.dir.resolve("real/linked"), this.dir.resolve("real/a"));
        Files.createSymbolicLink(this.dir.resolve("real/loop"), this.dir.resolve("real"));
        assertEquals(List.of(link.resolve("a"), link.resolve("linked"), link.resolve("sub/b")), FlowFile.list("**").transform(link));
    }

    @Test
    void whatIsNotADirectory() throws Exception
    {
        this.tree("file");
        assertThrows(NotDirectoryException.class, () -> FlowFile.list("**").transform(this.dir.resolve("file")));
        assertThrows(NoSuchFileException.class, () -> FlowFile.list("**").transform(this.dir.resolve("missing")));
    }

    @Test
    void aDirectoryThatCannotBeRead() throws Exception
    {
        this.tree("a", "secret/b");
        assertTrue(this.dir.resolve("secret").toFile().setReadable(false));
        assertThrows(AccessDeniedException.class, () -> FlowFile.list("**").transform(this.dir));
        assertEquals(List.of(this.dir.resolve("a")), FlowFile.list("*").transform(this.dir));
        assertTrue(this.dir.resolve("secret").toFile().setReadable(true));
    }

    /* Each file is replaced over and over: a listing has them all, and nothing of what is being written */
    @Test
    void listsWhileOthersWrite() throws Exception
    {
        var names = IntStream.range(100, 300).mapToObj(Integer::toString).toList();
        this.tree(names.toArray(String[]::new));
        var over = new AtomicBoolean();
        try (var writers = Executors.newVirtualThreadPerTaskExecutor()) {
            var writing = IntStream.range(0, 4).mapToObj(writer -> writers.submit(() -> {
                for (int i = writer; !over.get(); i += 7)
                    FlowFile.write().transform(new byte[10], this.dir.resolve(names.get(i % names.size())));
                return true;
            })).toList();
            try {
                var expected = names.stream().map(this.dir::resolve).toList();
                for (int i = 0; i < 300; i++)
                    assertEquals(expected, FlowFile.list("**").transform(this.dir));
            }
            finally {
                over.set(true);
            }
            for (var writer : writing)
                assertTrue(writer.get());
        }
    }

    private List<String> list(Runner runner, String glob, Path directory) throws RunException
    {
        var files = Flow.from(() -> directory).pipe(FlowFile.list(glob)).collect();
        return runner.run(files).get(files).stream().map(file -> directory.relativize(file).toString()).toList();
    }

    private void tree(String... files) throws IOException
    {
        for (var file : files)
        {
            Files.createDirectories(this.dir.resolve(file).getParent());
            Files.writeString(this.dir.resolve(file), file);
        }
    }

    static List<String> names(Path directory) throws IOException
    {
        try (var files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    /* A connection that stalls: only an interruption ends the read */
    private static final class Endless extends InputStream
    {
        private final CountDownLatch reading;

        Endless(CountDownLatch reading)
        {
            this.reading = reading;
        }

        @Override
        public int read() throws IOException
        {
            this.reading.countDown();
            try {
                new CountDownLatch(1).await();
                return -1;
            }
            catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
        }
    }
}
