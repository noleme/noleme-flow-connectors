package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static com.noleme.flow.connect.commons.slice.ContentsTest.read;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FilesWriteLinesTest
{
    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void inTheOrderOfTheStream(Runner runner) throws Exception
    {
        for (int count : List.of(0, 1, 2_000))
        {
            var file = numbers(count).pipe(new FilesWriteLines(Flow.from(() -> this.dir.resolve("new/all")))).collect();
            assertEquals(this.dir.resolve("new/all"), runner.run(file).get(file));
            assertEquals(IntStream.range(0, count).boxed().map(i -> "" + i).toList(), Files.readAllLines(this.dir.resolve("new/all")));
        }
        assertEquals(Set.of("new/all"), read(this.dir).keySet());
    }

    /* The order is lost, and nothing else: each line is whole */
    @ParameterizedTest @EnumSource
    void severalItemsAtOnce(Runner runner) throws Exception
    {
        var numbers = Flow.stream(() -> new IterableGenerator<>(IntStream.range(0, 2_000).boxed().toList())).setMaxParallelism(8)
            .pipe(i -> ("" + i).getBytes())
        ;
        var file = numbers.pipe(new FilesWriteLines(Flow.from(() -> this.dir.resolve("all.gz")), GZIPOutputStream::new)).collect();
        try (var in = new GZIPInputStream(Files.newInputStream(runner.run(file).get(file)))) {
            var lines = new String(in.readAllBytes()).lines().toList();
            assertEquals(2_000, lines.size());
            assertEquals(new TreeSet<>(IntStream.range(0, 2_000).mapToObj(i -> "" + i).toList()), new TreeSet<>(lines));
        }
    }

    /* Whether the item fails, or the file can't be written */
    @ParameterizedTest @EnumSource
    void aFailureLeavesThePreviousFile(Runner runner) throws Exception
    {
        var target = this.dir.resolve("all.gz");
        var before = Files.write(target, new byte[]{1, 2, 3});
        var fails = new AtomicBoolean(true);
        var item = numbers(1_000)
            .pipe(line -> {
                if (fails.get() && new String(line).equals("700"))
                    throw new IOException("made up");
                return line;
            })
            .pipe(new FilesWriteLines(Flow.from(() -> target), GZIPOutputStream::new))
            .collect()
        ;
        var through = numbers(1_000)
            .pipe(new FilesWriteLines(Flow.from(() -> target), out -> {
                if (fails.get())
                    throw new IOException("made up");
                return out;
            }))
            .collect()
        ;
        for (var file : List.of(item, through))
        {
            fails.set(true);
            Files.write(target, new byte[]{1, 2, 3});
            assertThrows(RunException.class, () -> runner.run(file));
            assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(before));
            assertEquals(Set.of("all.gz"), this.names());

            fails.set(false);
            assertEquals(target, runner.run(file).get(file));
            assertTrue(Files.size(target) > 1_000);
            assertEquals(Set.of("all.gz"), this.names());
        }
    }

    @ParameterizedTest @EnumSource
    void aFilePerItemOfTheStreamAroundIt(Runner runner) throws Exception
    {
        var each = Flow.stream(() -> new IterableGenerator<>(List.of("a", "b", "none"))).setMaxParallelism(3);
        var files = each
            .stream(name -> new IterableGenerator<>(name.equals("none") ? List.<String>of() : List.of(name + 1, name + 2)))
            .pipe(String::getBytes)
            .pipe(new FilesWriteLines(each.pipe(this.dir::resolve)))
            .accumulate()
            .collect()
        ;
        assertEquals(List.of(this.dir.resolve("a"), this.dir.resolve("b"), this.dir.resolve("none")), List.copyOf(runner.run(files).get(files)));
        assertEquals(Map.of("a", "a1\na2\n", "b", "b1\nb2\n", "none", ""), read(this.dir));
    }

    private Set<String> names() throws IOException
    {
        try (var files = Files.list(this.dir)) {
            return new TreeSet<>(files.map(file -> file.getFileName().toString()).toList());
        }
    }

    private static FlowOut<byte[]> numbers(int count)
    {
        return Flow.stream(() -> new IterableGenerator<>(IntStream.range(0, count).boxed().toList())).pipe(i -> ("" + i).getBytes());
    }
}
