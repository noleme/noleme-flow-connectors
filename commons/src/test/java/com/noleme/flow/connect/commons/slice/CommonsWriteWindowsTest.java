package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.noleme.flow.connect.commons.slice.ContentsTest.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommonsWriteWindowsTest
{
    /* Minutes since midnight, some of them out of order */
    private static final List<Integer> MINUTES = List.of(5, 70, 58, 65, 130, 119, 200);

    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void aFilePerHour(Runner runner) throws Exception
    {
        var files = this.write(minutes(Next.end()), new AtomicBoolean()).accumulate().collect();
        assertEquals(List.of("0", "1", "2", "3").stream().map(this.dir::resolve).toList(), List.copyOf(runner.run(files).get(files)));
        assertEquals(Map.of("0", "[5, 58]", "1", "[70, 65, 119]", "2", "[130]", "3", "[200]"), read(this.dir));
    }

    /* The last hour isn't over: it's left to the next run */
    @ParameterizedTest @EnumSource
    void onlyWhatIsOver(Runner runner) throws Exception
    {
        runner.run(this.write(minutes(Next.stop()), new AtomicBoolean()));
        assertEquals(Map.of("0", "[5, 58]", "1", "[70, 65, 119]", "2", "[130]"), read(this.dir));
    }

    @ParameterizedTest @EnumSource
    void anHourThatFails(Runner runner) throws Exception
    {
        var fails = new AtomicBoolean(true);
        var written = this.write(minutes(Next.end()), fails);
        assertThrows(RunException.class, () -> runner.run(written));
        assertEquals(false, read(this.dir).containsKey("1"));

        fails.set(false);
        runner.run(written);
        assertEquals(4, read(this.dir).size());
    }

    private FlowOut<Path> write(FlowOut<Integer> minutes, AtomicBoolean fails)
    {
        return minutes.pipe(new CommonsWriteWindows<>(
            Duration.ofHours(1),
            (Collection<Integer> hour) -> {
                if (fails.get() && hour.contains(70))
                    throw new IOException("made up");
                return List.copyOf(hour).toString().getBytes();
            },
            start -> this.dir.resolve("" + start.getEpochSecond() / 3_600),
            FlowFile.write()
        ));
    }

    private static FlowOut<Integer> minutes(Next<Integer> last)
    {
        return Flow
            .stream(() -> {
                var minutes = MINUTES.iterator();
                return () -> minutes.hasNext() ? Next.item(minutes.next()) : last;
            })
            .timed(minute -> Instant.EPOCH.plusSeconds(minute * 60), Watermarks.bounded(Duration.ofMinutes(15)))
        ;
    }
}
