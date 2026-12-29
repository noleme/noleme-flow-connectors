package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.Broken;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContentsTest
{
    private final Opened opened = new Opened();
    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void fromADirectoryToAnother(Runner runner) throws Exception
    {
        var expected = new TreeMap<>(Map.of("a.txt", "a", "2026/12/é b.txt", "b", "empty", "", "large", "x".repeat(1_000_000)));
        IntStream.range(0, 50).forEach(i -> expected.put("many/" + i, "" + i));
        var from = this.dir.resolve("from");
        write(from, expected);

        var to = this.dir.resolve("to");
        var saved = Flow.from(() -> from).pipe(new FilesOpenAll("**", 4)).pipe(new FilesSaveAll(to)).accumulate().collect();
        assertEquals(expected.keySet().stream().map(to::resolve).sorted().toList(), List.copyOf(runner.run(saved).get(saved)));
        assertEquals(expected, read(to));
    }

    /* A name doesn't depend on how the directory is written */
    @ParameterizedTest @EnumSource
    void namesAreRelative(Runner runner) throws Exception
    {
        write(this.dir.resolve("in"), Map.of("a.csv", "", "b/c.csv", "", "b/d.txt", ""));
        for (var directory : List.of(this.dir.resolve("in"), this.dir.resolve("in/b/.."), Path.of("").toAbsolutePath().relativize(this.dir.resolve("in"))))
        {
            for (var expected : Map.of("*.csv", List.of("a.csv"), "**.csv", List.of("a.csv", "b/c.csv")).entrySet())
            {
                var names = Flow.from(() -> directory).pipe(new FilesOpenAll(expected.getKey(), 1)).name().accumulate().collect();
                assertEquals(expected.getValue(), List.copyOf(runner.run(names).get(names)));
            }
        }
    }

    @ParameterizedTest @EnumSource
    void aFewAreOpenAtOnce(Runner runner) throws Exception
    {
        write(this.dir, Map.of("1", "1", "2", "2", "3", "3", "4", "4", "5", "5", "6", "6", "7", "7", "8", "8"));
        var files = new ConcurrentLinkedQueue<InputStream>();
        var most = new AtomicInteger();
        var fails = new AtomicBoolean(true);
        var seen = Flow.from(() -> this.dir).pipe(new FilesOpenAll("*", 3)).content().sink(in -> {
            files.add(in);
            /* So that the others have the time to open theirs */
            Thread.sleep(5);
            /* A copy: once one is closed, another one may be opened, and be found here too */
            most.accumulateAndGet((int) List.copyOf(files).stream().filter(ContentsTest::isOpen).count(), Math::max);
            if (files.size() > 4 && fails.get())
                throw new IOException("made up");
        });
        assertThrows(RunException.class, () -> runner.run(seen));
        assertTrue(files.stream().noneMatch(ContentsTest::isOpen));

        files.clear();
        fails.set(false);
        runner.run(seen);
        assertEquals(8, files.size());
        assertTrue(files.stream().noneMatch(ContentsTest::isOpen));
        assertTrue(most.get() <= 3, most + " files were open at once");
    }

    @ParameterizedTest @EnumSource
    void aMissingDirectory(Runner runner)
    {
        var missing = Flow.from(() -> this.dir.resolve("none")).pipe(new FilesOpenAll("*", 1)).name();
        var failure = assertThrows(RunException.class, () -> runner.run(missing));
        assertTrue(failure.getMessage().contains("(in open files#1"), failure.getMessage());
    }

    @ParameterizedTest @EnumSource
    void aNameThatLeadsOut(Runner runner) throws Exception
    {
        var in = Files.createDirectory(this.dir.resolve("in"));
        for (var name : List.of("../out", "/out", "a/", ""))
        {
            var out = new Contents(Flow.from(() -> name), Flow.open(this::content)).pipe(new FilesSaveAll(in));
            var failure = assertThrows(RunException.class, () -> runner.run(out));
            assertTrue(failure.getMessage().contains("(in save files#1"), failure.getMessage());
            assertEquals(Set.of(), read(this.dir).keySet());
        }
        assertEquals(0, this.opened.stillOpen());
    }

    /* No part of a file is left, the previous one stays, and the next run writes the new one */
    @ParameterizedTest @EnumSource
    void aConnectionThatDrops(Runner runner) throws Exception
    {
        write(this.dir, Map.of("b", "previous"));
        var drops = new AtomicBoolean(true);
        var each = Flow.stream(() -> new IterableGenerator<>(List.of("a", "b", "c"))).setMaxParallelism(3);
        var saved = new Contents(each, each.open(this.opened.counting(name -> drops.get() && name.equals("b")
            ? new SequenceInputStream(new ByteArrayInputStream(new byte[10]), new Broken(100_000))
            : this.content()
        )))
            .pipe(new FilesSaveAll(this.dir))
        ;
        assertThrows(RunException.class, () -> runner.run(saved));
        assertEquals("previous", read(this.dir).get("b"));
        assertTrue(Set.of("a", "b", "c").containsAll(read(this.dir).keySet()));

        drops.set(false);
        runner.run(saved);
        assertEquals(Map.of("a", "new", "b", "new", "c", "new"), read(this.dir));
        assertTrue(this.opened.total() > 3);
        assertEquals(0, this.opened.stillOpen());
    }

    private InputStream content()
    {
        return new ByteArrayInputStream("new".getBytes());
    }

    private static boolean isOpen(InputStream file)
    {
        try {
            file.available();
            return true;
        }
        catch (IOException _) {
            return false;
        }
    }

    static void write(Path directory, Map<String, String> files) throws IOException
    {
        for (var file : files.entrySet())
        {
            Files.createDirectories(directory.resolve(file.getKey()).getParent());
            Files.writeString(directory.resolve(file.getKey()), file.getValue());
        }
    }

    /**
     * @return the files of a directory at any depth, temporary ones included, with their contents
     */
    static Map<String, String> read(Path directory) throws IOException
    {
        var files = new TreeMap<String, String>();
        try (var paths = Files.walk(directory)) {
            for (var path : new TreeSet<>(paths.filter(Files::isRegularFile).toList()))
                files.put(directory.relativize(path).toString(), Files.readString(path));
        }
        assertFalse(files.containsKey(""));
        return files;
    }
}
