package com.noleme.flow.connect.archive.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.archive.Archives;
import com.noleme.flow.connect.archive.FlowArchive;
import com.noleme.flow.connect.commons.slice.SaveFiles;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenArchiveTest
{
    @TempDir
    private Path dir;

    @ParameterizedTest @EnumSource
    void unpacks(Runner runner) throws Exception
    {
        var files = IntStream.range(0, 100).mapToObj(i -> Archives.file(i % 7 + "/" + i, "content " + i)).toList();
        var opened = new Opened();
        runner.run(Flow.from(() -> Archives.zip(files))
            .open(opened.counting(ByteArrayInputStream::new))
            .pipe(new OpenArchive(FlowArchive.unzip(100), 4))
            .pipe(new SaveFiles(this.dir)));

        for (var file : files)
            assertEquals(new String(file.content()), Files.readString(this.dir.resolve(file.name())));
        assertEquals(1, opened.total());
        assertEquals(0, opened.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void aNameThatLeadsOut(Runner runner) throws Exception
    {
        var archive = Archives.tar(List.of(Archives.file("../out", "mine")));
        var failure = assertThrows(RunException.class, () -> runner.run(Flow.<InputStream>from(() -> new ByteArrayInputStream(archive))
            .pipe(new OpenArchive(FlowArchive.untar(100), 4))
            .pipe(new SaveFiles(this.dir.resolve("in")))));
        assertTrue(failure.getCause().getMessage().contains("../out"), failure.getCause().getMessage());
        assertFalse(Files.exists(this.dir.resolve("out")));
    }

    @ParameterizedTest @EnumSource
    void noMoreThanTheLimitInMemory(Runner runner) throws Exception
    {
        var archive = Archives.tar(IntStream.range(0, 50).mapToObj(i -> Archives.file("" + i, "x")).toList());
        var inMemory = new AtomicInteger();
        var most = new AtomicInteger();
        /* The first ones wait for each other: otherwise, one may be done before the next one is there */
        var together = new CountDownLatch(runner == Runner.SERIAL ? 1 : 3);
        var contents = Flow.<InputStream>from(() -> new ByteArrayInputStream(archive)).pipe(new OpenArchive(FlowArchive.untar(100), 3));
        runner.run(contents.content().sink(_ -> {
            most.accumulateAndGet(inMemory.incrementAndGet(), Math::max);
            together.countDown();
            together.await(10, TimeUnit.SECONDS);
            Thread.sleep(2);
            inMemory.decrementAndGet();
        }));
        assertEquals(runner == Runner.SERIAL ? 1 : 3, most.get());
    }
}
