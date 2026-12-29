package com.noleme.flow.connect.archive.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.archive.Archives;
import com.noleme.flow.connect.archive.FlowArchive;
import com.noleme.flow.connect.commons.slice.FilesSaveAll;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Overlap;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveOpenFilesTest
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
            .pipe(new ArchiveOpenFiles(FlowArchive.unzip(100), 4))
            .pipe(new FilesSaveAll(this.dir)));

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
            .pipe(new ArchiveOpenFiles(FlowArchive.untar(100), 4))
            .pipe(new FilesSaveAll(this.dir.resolve("in")))));
        assertTrue(failure.getCause().getMessage().contains("../out"), failure.getCause().getMessage());
        assertFalse(Files.exists(this.dir.resolve("out")));
    }

    @ParameterizedTest @EnumSource
    void noMoreThanTheLimitInMemory(Runner runner) throws Exception
    {
        var archive = Archives.tar(IntStream.range(0, 50).mapToObj(i -> Archives.file("" + i, "x")).toList());
        int expected = runner == Runner.SERIAL ? 1 : 3;
        var inMemory = new Overlap(expected);
        var contents = Flow.<InputStream>from(() -> new ByteArrayInputStream(archive)).pipe(new ArchiveOpenFiles(FlowArchive.untar(100), 3));
        runner.run(contents.content().sink(_ -> {
            try (var _ = inMemory.enter()) {
                Thread.sleep(2);
            }
        }));
        assertEquals(expected, inMemory.most());
    }
}
