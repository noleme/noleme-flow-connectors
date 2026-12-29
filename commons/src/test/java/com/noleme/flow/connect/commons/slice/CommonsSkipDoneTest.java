package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowFile;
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
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.noleme.flow.connect.commons.slice.ContentsTest.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommonsSkipDoneTest
{
    @TempDir
    private Path dir;

    /* A run that stops halfway, then one that does the rest, then one that has nothing to do */
    @ParameterizedTest @EnumSource
    void eachRunDoesWhatIsLeft(Runner runner) throws Exception
    {
        ContentsTest.write(this.dir, Map.of("a", "before"));
        var handled = new ConcurrentSkipListSet<String>();
        var fails = new AtomicBoolean(true);
        var todo = Flow.stream(() -> new IterableGenerator<>(List.of("a", "b", "c", "d"))).setMaxParallelism(2)
            .pipe(new CommonsSkipDone<String, Path>(this.dir::resolve, Files::exists))
        ;
        var done = todo.source()
            .pipe(name -> {
                if (name.equals("c") && fails.get())
                    throw new IOException("made up");
                handled.add(name);
                return name.getBytes();
            })
            .join(todo.target(), FlowFile.write())
            .accumulate()
            .collect()
        ;
        assertThrows(RunException.class, () -> runner.run(done));
        assertEquals(false, handled.contains("a"));

        fails.set(false);
        handled.removeIf(name -> !Files.exists(this.dir.resolve(name)));
        var first = Set.copyOf(handled);
        handled.clear();
        var left = List.of("b", "c", "d").stream().filter(name -> !first.contains(name)).toList();
        assertEquals(left.stream().map(this.dir::resolve).toList(), List.copyOf(runner.run(done).get(done)));
        assertEquals(left, List.copyOf(handled));
        assertEquals(Map.of("a", "before", "b", "b", "c", "c", "d", "d"), read(this.dir));

        assertEquals(List.of(), List.copyOf(runner.run(done).get(done)));
        assertEquals(left, List.copyOf(handled));
    }

    @ParameterizedTest @EnumSource
    void outsideOfAStream(Runner runner) throws Exception
    {
        for (boolean isDone : List.of(false, true))
        {
            var todo = Flow.from(() -> "a").pipe(new CommonsSkipDone<String, Integer>(String::length, _ -> isDone));
            var both = todo.source().join(todo.target(), (source, target) -> source + target).collect();
            assertEquals(isDone, runner.run(both).get(both) == null);
        }
    }
}
