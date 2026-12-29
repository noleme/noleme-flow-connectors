package com.noleme.flow.connect.s3.slice;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.commons.slice.FilesOpenAll;
import com.noleme.flow.connect.commons.slice.FilesSaveAll;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Entry;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.connect.s3.step.S3CopyObject;
import com.noleme.flow.connect.support.FakeS3;
import com.noleme.flow.connect.support.FakeS3.Fault;
import com.noleme.flow.connect.support.FakeS3.Request;
import com.noleme.flow.connect.support.Overlap;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class S3SlicesTest
{
    @TempDir
    private Path dir;
    private FakeS3 fake;
    private S3Client s3;

    @BeforeEach
    void start() throws Exception
    {
        this.fake = new FakeS3();
        /* As many connections as objects at once: one that isn't given back is missed at once */
        this.s3 = this.fake.builder()
            .httpClientBuilder(Apache5HttpClient.builder().maxConnections(4).connectionAcquisitionTimeout(Duration.ofSeconds(2)))
            .build()
        ;
    }

    @AfterEach
    void stop()
    {
        this.s3.close();
        this.fake.close();
    }

    /* A directory to a bucket, then to another directory, with one object that goes in parts */
    @ParameterizedTest @EnumSource
    void thereAndBack(Runner runner) throws Exception
    {
        var from = this.dir.resolve("from");
        var names = new TreeSet<>(Set.of("a.txt", "2026/12/é b.txt", "empty", "large"));
        IntStream.range(0, 30).forEach(i -> names.add("many/" + i));
        for (var name : names)
        {
            Files.createDirectories(from.resolve(name).getParent());
            Files.write(from.resolve(name), name.equals("empty") ? new byte[0] : name.equals("large") ? new byte[17_000_000] : name.getBytes());
        }
        var uploaded = Flow.from(() -> from).pipe(new FilesOpenAll("**", 4)).pipe(new S3SaveObjects(this.s3, S3Location.of("s3://backup/2026/"))).accumulate().collect();
        assertEquals(names, new TreeSet<>(runner.run(uploaded).get(uploaded).stream().map(at -> at.key().substring(5)).toList()));
        assertEquals(new TreeSet<>(names.stream().map("2026/"::concat).toList()), this.fake.bucket("backup").keySet());
        assertEquals(1, this.fake.requests(request -> request.query().containsKey("uploads")).size());

        /* What some tools create for a directory */
        this.fake.bucket("backup").put("2026/many/", new byte[0]);
        var to = this.dir.resolve("to");
        var saved = Flow.from(() -> S3Location.of("s3://backup/2026/")).pipe(new S3OpenObjects(this.s3, 4)).pipe(new FilesSaveAll(to)).accumulate(Collection::size).collect();
        assertEquals(names.size(), runner.run(saved).get(saved));
        for (var name : names)
            assertArrayEquals(Files.readAllBytes(from.resolve(name)), Files.readAllBytes(to.resolve(name)), name);
    }

    @ParameterizedTest @EnumSource
    void namesStartAfterThePrefix(Runner runner) throws Exception
    {
        for (var key : List.of("2026/1/a", "2026/12/b", "2027/c"))
            this.fake.bucket("x").put(key, key.getBytes());
        var expected = Map.of(
            "s3://x", List.of("2026/1/a", "2026/12/b", "2027/c"),
            "s3://x/2026/", List.of("1/a", "12/b"),
            "s3://x/2026/1", List.of("1/a", "12/b"),
            "s3://x/2026/12/", List.of("b"),
            "s3://x/2025/", List.of()
        );
        for (var prefix : expected.keySet())
        {
            var names = Flow.from(() -> S3Location.of(prefix)).pipe(new S3OpenObjects(this.s3, 2)).name().accumulate().collect();
            assertEquals(expected.get(prefix), List.copyOf(runner.run(names).get(names)));
        }
    }

    @ParameterizedTest @EnumSource
    void aFewAreOpenAtOnce(Runner runner) throws Exception
    {
        IntStream.range(0, 20).forEach(i -> this.fake.bucket("x").put("" + (10 + i), new byte[1]));
        int expected = runner == Runner.SERIAL ? 1 : 2;
        var open = new Overlap(expected);
        runner.run(Flow.from(() -> S3Location.of("s3://x")).pipe(new S3OpenObjects(this.s3, 2)).content().sink(_ -> {
            try (var _ = open.enter()) {
                Thread.sleep(5);
            }
        }));
        assertEquals(expected, open.most());
    }

    @ParameterizedTest @EnumSource
    void toAWholeBucket(Runner runner) throws Exception
    {
        runner.run(new Contents(Flow.from(() -> "a/b"), Flow.open(() -> (InputStream) new ByteArrayInputStream(new byte[1]))).pipe(new S3SaveObjects(this.s3, S3Location.of("s3://x"))));
        assertEquals(Set.of("a/b"), this.fake.bucket("x").keySet());
    }

    @Test
    void aPrefixWithoutItsSlash()
    {
        assertThrows(IllegalArgumentException.class, () -> new S3SaveObjects(this.s3, S3Location.of("s3://x/2026")));
    }

    @ParameterizedTest @EnumSource
    void anObjectThatIsCut(Runner runner) throws Exception
    {
        IntStream.range(0, 20).forEach(i -> this.fake.bucket("x").put("" + (10 + i), new byte[100_000]));
        var saved = Flow.from(() -> S3Location.of("s3://x")).pipe(new S3OpenObjects(this.s3, 4)).pipe(new FilesSaveAll(this.dir));
        this.fake.fail(Fault.CUT, request -> request.key().equals("15"));
        var failure = assertThrows(RunException.class, () -> runner.run(saved));
        assertTrue(failure.getMessage().contains("(in save files#1"), failure.getMessage());
        assertTrue(failure.getCause().getMessage().startsWith("cannot read s3://x/15"), failure.getCause().getMessage());
        assertTrue(this.names().stream().noneMatch(name -> name.startsWith("15")));

        this.fake.recover();
        runner.run(saved);
        assertEquals(20, this.names().size());
    }

    @ParameterizedTest @EnumSource
    void linesOfAnObject(Runner runner) throws Exception
    {
        for (int count : List.of(0, 1, 2_000))
        {
            var object = this.lines(numbers(count), GZIPOutputStream::new).collect();
            assertEquals(S3Location.of("s3://x/all"), runner.run(object).get(object));
            try (var in = new GZIPInputStream(new ByteArrayInputStream(this.fake.bucket("x").get("all")))) {
                assertEquals(IntStream.range(0, count).mapToObj(i -> "" + i).toList(), new String(in.readAllBytes()).lines().toList());
            }
            assertEquals(Set.of(), this.names());
        }
    }

    /* An item that fails, then an upload that is refused */
    @ParameterizedTest @EnumSource
    void linesThatFail(Runner runner) throws Exception
    {
        this.fake.bucket("x").put("all", "previous".getBytes());
        var item = this.lines(numbers(1_000).pipe(line -> {
            if (new String(line).equals("700"))
                throw new IOException("made up");
            return line;
        }), out -> out);
        assertThrows(RunException.class, () -> runner.run(item));
        assertEquals("previous", this.fake.text("x", "all"));
        assertEquals(Set.of(), this.names());

        var lines = this.lines(numbers(2), out -> out);
        this.fake.fail(Fault.REFUSED, request -> request.method().equals("PUT"));
        assertThrows(RunException.class, () -> runner.run(lines));
        assertEquals("previous", this.fake.text("x", "all"));
        assertEquals(Set.of(), this.names());

        this.fake.recover();
        runner.run(lines);
        assertEquals("0\n1\n", this.fake.text("x", "all"));
        assertEquals(Set.of(), this.names());
    }

    /* What comes after a move finds nothing where the object was */
    @ParameterizedTest @EnumSource
    void moves(Runner runner) throws Exception
    {
        IntStream.range(0, 30).forEach(i -> this.fake.bucket("x").put("new/" + (10 + i), ("" + i).getBytes()));
        var left = this.moved(from -> new S3Location("archive", from.key().substring(4)))
            .pipe(to -> this.fake.bucket("x").containsKey("new/" + to.key()) ? "both" : to.key())
            .accumulate()
            .collect()
        ;
        assertEquals(IntStream.range(0, 30).mapToObj(i -> "" + (10 + i)).toList(), List.copyOf(runner.run(left).get(left)));
        assertTrue(this.fake.bucket("x").isEmpty());
        IntStream.range(0, 30).forEach(i -> assertEquals("" + i, this.fake.text("archive", "" + (10 + i))));
    }

    /* Nothing is lost if the copy fails, even once S3 has started to answer, nor if an object would be moved to itself */
    @ParameterizedTest @EnumSource
    void movesThatFail(Runner runner) throws Exception
    {
        this.fake.bucket("x").put("new/a", "a".getBytes());
        assertThrows(RunException.class, () -> runner.run(this.moved(from -> from)));
        assertEquals("a", this.fake.text("x", "new/a"));

        var moved = this.moved(_ -> S3Location.of("s3://x/old/a"));
        for (var fault : List.of(Fault.FORBIDDEN, Fault.LATE))
        {
            this.fake.fail(fault, S3SlicesTest::isCopy);
            assertThrows(RunException.class, () -> runner.run(moved));
            assertEquals(Set.of("new/a"), this.fake.bucket("x").keySet());
        }
        /* It isn't deleted: the next run copies it again */
        this.fake.fail(Fault.FORBIDDEN, request -> request.method().equals("DELETE"));
        assertThrows(RunException.class, () -> runner.run(moved));
        assertEquals(Set.of("new/a", "old/a"), this.fake.bucket("x").keySet());

        this.fake.recover();
        runner.run(moved);
        assertEquals(Set.of("old/a"), this.fake.bucket("x").keySet());
    }

    /* What is moved in the flow of the content that it holds */
    @ParameterizedTest @EnumSource
    void movedOnceItIsSaved(Runner runner) throws Exception
    {
        this.fake.bucket("x").put("new/a", "a".getBytes());
        var incoming = Flow.from(() -> S3Location.of("s3://x/new/")).stream(FlowS3.list(this.s3)).pipe(S3Entry::location);
        var saved = new Contents(incoming.pipe(S3Location::key), incoming.open(FlowS3.read(this.s3))).pipe(new FilesSaveAll(this.dir));
        var archived = incoming.waitFor(saved).pipe(new S3MoveObjects(this.s3, from -> new S3Location("archive", from.key())));

        this.fake.fail(Fault.CUT, _ -> true);
        assertThrows(RunException.class, () -> runner.run(archived));
        assertEquals(Set.of("new/a"), this.fake.bucket("x").keySet());

        this.fake.recover();
        runner.run(archived);
        assertEquals("a", Files.readString(this.dir.resolve("new/a")));
        assertEquals(Set.of("new/a"), this.fake.bucket("archive").keySet());
        assertEquals(Set.of(), this.fake.bucket("x").keySet());
    }

    /* What a file can say, without a function */
    @ParameterizedTest @EnumSource
    void copiesGoUnderAPrefix(Runner runner) throws Exception
    {
        this.fake.bucket("x").putAll(Map.of("new/a", "a".getBytes(), "new/b", "b".getBytes(), "kept/new/a", "a".getBytes()));
        var objects = Flow.from(() -> S3Location.of("s3://x/new/")).pipe(new S3ListObjects(this.s3, 2));

        var missing = objects.pipe(new S3MissingCopies(this.s3, "x", "kept/"));
        var copied = missing.source().join(missing.target(), new S3CopyObject(this.s3)).accumulate().collect();
        assertEquals(List.of(S3Location.of("s3://x/kept/new/b")), List.copyOf(runner.run(copied).get(copied)));

        runner.run(objects.pipe(new S3MoveObjects(this.s3, "x", "old/")));
        assertEquals(Set.of("kept/new/a", "kept/new/b", "old/new/a", "old/new/b"), this.fake.bucket("x").keySet());
    }

    @ParameterizedTest @EnumSource
    void itemsOfAnyTypeMakeLines(Runner runner) throws Exception
    {
        var items = Flow.<Object>stream(() -> new IterableGenerator<>(List.of("a", "b".getBytes(), Map.of("c", 1))));
        runner.run(new S3WriteItemsToObject(this.s3, true).apply(new S3WriteItemsToObject.Lines(items, Flow.from(() -> S3Location.of("s3://x/all")))));
        try (var written = new GZIPInputStream(new ByteArrayInputStream(this.fake.bucket("x").get("all")))) {
            assertEquals("a\nb\n{\"c\":1}\n", new String(written.readAllBytes()));
        }
    }

    private FlowOut<S3Location> moved(Transformer<S3Location, S3Location> target)
    {
        return Flow.from(() -> S3Location.of("s3://x/new/"))
            .stream(FlowS3.list(this.s3)).setMaxParallelism(4)
            .pipe(S3Entry::location)
            .pipe(new S3MoveObjects(this.s3, target))
        ;
    }

    private FlowOut<S3Location> lines(FlowOut<byte[]> lines, Transformer<OutputStream, OutputStream> through)
    {
        return lines.pipe(new S3WriteLinesToObject(this.s3, this.dir, Flow.from(() -> S3Location.of("s3://x/all")), through));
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

    private static boolean isCopy(Request request)
    {
        return request.headers().containsKey("x-amz-copy-source");
    }
}
