package com.noleme.flow.connect.s3;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.Broken;
import com.noleme.flow.connect.support.FakeS3;
import com.noleme.flow.connect.support.FakeS3.Fault;
import com.noleme.flow.connect.support.FakeS3.Request;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.SequenceInputStream;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.noleme.flow.connect.s3.FlowS3ReadTest.assertStartsWith;
import static com.noleme.flow.connect.s3.FlowS3ReadTest.stream;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowS3WriteTest
{
    private static final S3Location AT = S3Location.of("s3://reports/a b/é.json");
    private static final int PART = 16 * 1024 * 1024;

    private final Opened opened = new Opened();
    private FakeS3 fake;
    private S3Client s3;

    @BeforeEach
    void start() throws Exception
    {
        this.fake = new FakeS3();
        this.s3 = this.fake.builder().build();
    }

    @AfterEach
    void stop()
    {
        this.s3.close();
        this.fake.close();
    }

    @ParameterizedTest @EnumSource
    void writes(Runner runner) throws Exception
    {
        for (var content : List.of("first", "second", ""))
        {
            var written = Flow.from(content::getBytes).join(Flow.from(() -> AT), FlowS3.write(this.s3)).collect();
            assertEquals(AT, runner.run(written).get(written));
            assertEquals(content, this.fake.text("reports", AT.key()));
        }
    }

    @ParameterizedTest @EnumSource
    void writesOnlyOnce(Runner runner) throws Exception
    {
        this.fake.bucket("reports").put("0", "previous".getBytes());
        var items = Flow.stream(() -> stream(IntStream.range(0, 200).boxed().toList())).setMaxParallelism(16);
        var written = items
            .pipe(item -> ("item " + item).getBytes())
            .join(items.pipe(item -> new S3Location("reports", "" + item % 10)), FlowS3.writeIfAbsent(this.s3))
            .accumulate((Collection<S3Location> all) -> List.copyOf(all))
            .collect()
        ;
        /* What the first write leaves is what stays, whichever that is */
        var first = new ConcurrentHashMap<String, String>();
        this.fake.watch(request -> this.fake.bucket("reports").forEach((key, content) -> first.putIfAbsent(key, new String(content))));
        assertEquals(IntStream.range(0, 200).mapToObj(i -> new S3Location("reports", "" + i % 10)).toList(), runner.run(written).get(written));
        assertEquals("previous", this.fake.text("reports", "0"));
        assertEquals(10, this.fake.bucket("reports").size());
        first.forEach((key, content) -> assertEquals(content, this.fake.text("reports", key)));
    }

    /* Two writes at the same time: S3 may refuse one before either is over */
    @Test
    void aConflict() throws Exception
    {
        var requests = new AtomicInteger();
        this.fake.fail(Fault.CONFLICT, _ -> requests.incrementAndGet() <= 2);
        assertEquals(AT, FlowS3.writeIfAbsent(this.s3).transform("new".getBytes(), AT));
        assertEquals("new", this.fake.text("reports", AT.key()));
        assertEquals(3, requests.get());

        this.fake.fail(Fault.CONFLICT, _ -> true);
        this.assertNotWritten(FlowS3.writeIfAbsent(this.s3), "CONFLICT");
        this.fake.fail(Fault.REFUSED, _ -> true);
        this.assertNotWritten(FlowS3.writeIfAbsent(this.s3), "REFUSED");
    }

    /* Around the size of a part, and beyond */
    @ParameterizedTest @ValueSource(ints = {0, 1, PART - 1, PART, PART + 1, 2 * PART, 40_000_000})
    void writesAStreamOfAnySize(int size) throws Exception
    {
        var content = new byte[size];
        new Random(size).nextBytes(content);
        for (var runner : List.of(Runner.SERIAL, Runner.PARALLEL))
        {
            int before = this.requests(FlowS3WriteTest::isPart);
            var written = Flow.from(() -> content).open(this.opened.counting(ByteArrayInputStream::new))
                .join(Flow.from(() -> AT), FlowS3.writeStream(this.s3))
                .collect()
            ;
            assertEquals(AT, runner.run(written).get(written));
            assertArrayEquals(content, this.fake.bucket("reports").get(AT.key()));
            assertEquals(size < PART ? 0 : Math.ceilDiv(size, PART), this.requests(FlowS3WriteTest::isPart) - before);
        }
        assertEquals(0, this.fake.openUploads());
        assertEquals(2, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    /* The client sends that part again: it has to be the same */
    @Test
    void aPartThatIsSentAgain() throws Exception
    {
        var content = new byte[2 * PART + 10];
        new Random(1).nextBytes(content);
        var failures = new AtomicInteger();
        this.fake.fail(Fault.UNAVAILABLE, request -> request.isPart(2) && failures.incrementAndGet() <= 2);
        FlowS3.writeStream(this.s3).transform(new ByteArrayInputStream(content), AT);
        assertEquals(3, failures.get());
        assertArrayEquals(content, this.fake.bucket("reports").get(AT.key()));
    }

    /* Whichever request is refused, the parts are deleted, and the previous object stays */
    @ParameterizedTest @EnumSource
    void anUploadThatIsRefused(Runner runner) throws Exception
    {
        this.fake.bucket("reports").put(AT.key(), "previous".getBytes());
        var written = Flow.from(() -> new byte[2 * PART + 10]).open(this.opened.counting(ByteArrayInputStream::new))
            .join(Flow.from(() -> AT), FlowS3.writeStream(this.s3))
        ;
        var points = List.<Predicate<Request>>of(
            request -> request.query().containsKey("uploads"),
            request -> request.isPart(1),
            request -> request.isPart(3),
            request -> request.method().equals("POST") && request.query().containsKey("uploadId")
        );
        for (var point : points)
        {
            this.fake.fail(Fault.REFUSED, point);
            assertStartsWith("cannot write " + AT + ": REFUSED", assertThrows(RunException.class, () -> runner.run(written)).getCause());
            assertEquals(0, this.fake.openUploads());
            assertEquals("previous", this.fake.text("reports", AT.key()));
        }
        this.fake.recover();
        runner.run(written);
        assertEquals(2 * PART + 10, this.fake.bucket("reports").get(AT.key()).length);
        assertEquals(5, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @ParameterizedTest @EnumSource
    void aSourceThatDrops(Runner runner) throws Exception
    {
        for (int after : List.of(100, PART + 100))
        {
            var runs = new AtomicInteger();
            var written = Flow.from(runs::incrementAndGet)
                .open(this.opened.counting(run -> run == 1 ? new Broken(after) : new ByteArrayInputStream(new byte[after])))
                .join(Flow.from(() -> AT), FlowS3.writeStream(this.s3))
            ;
            assertEquals("dropped", assertThrows(RunException.class, () -> runner.run(written)).getCause().getMessage());
            assertEquals(0, this.fake.openUploads());
            assertNull(this.fake.bucket("reports").get(AT.key()));

            runner.run(written);
            assertEquals(after, this.fake.bucket("reports").remove(AT.key()).length);
        }
        assertEquals(0, this.opened.stillOpen());
    }

    /* Such as a lack of memory */
    @Test
    void anErrorDeletesThePartsAsWell()
    {
        var error = new OutOfMemoryError("not really");
        var content = new SequenceInputStream(new ByteArrayInputStream(new byte[PART]), new InputStream() {
            @Override
            public int read()
            {
                throw error;
            }
        });
        assertSame(error, assertThrows(OutOfMemoryError.class, () -> FlowS3.writeStream(this.s3).transform(content, AT)));
        assertEquals(1, this.requests(FlowS3WriteTest::isPart));
        assertEquals(0, this.fake.openUploads());
    }

    /* The first failure is the one that tells what went wrong */
    @Test
    void anAbortThatIsRefused()
    {
        this.fake.fail(Fault.REFUSED, request -> request.isPart(2) || request.method().equals("DELETE"));
        var failure = assertThrows(IOException.class, () -> FlowS3.writeStream(this.s3).transform(new ByteArrayInputStream(new byte[2 * PART]), AT));
        assertStartsWith("cannot write " + AT, failure);
        assertEquals(1, failure.getSuppressed().length);
        assertEquals(1, this.fake.openUploads());
    }

    /* The other items are uploading when one fails: the run interrupts them, and the client sends nothing from such a thread */
    @ParameterizedTest @EnumSource(names = {"PARALLEL", "SHUFFLED"})
    void anInterruptedRun(Runner runner) throws Exception
    {
        var uploading = new CountDownLatch(3);
        var runs = new AtomicInteger();
        this.fake.watch(request -> {
            if (request.isPart(2))
                uploading.countDown();
        });
        var items = Flow.from(runs::incrementAndGet).stream(_ -> stream(List.of(0, 1, 2, 3))).setMaxParallelism(4);
        var written = items
            .open(this.opened.counting(item -> {
                var parts = new ByteArrayInputStream(new byte[2 * PART]);
                if (runs.get() > 1)
                    return parts;
                /* Without an end: one that is ahead of the others would be whole before the run interrupts it */
                if (item > 0)
                    return new SequenceInputStream(parts, new Endless());
                uploading.await();
                throw new IOException("refused");
            }))
            .join(items.pipe(item -> new S3Location("reports", "" + item)), FlowS3.writeStream(this.s3))
            .accumulate(Collection::size)
            .collect()
        ;
        assertEquals("refused", assertThrows(RunException.class, () -> runner.run(written)).getCause().getMessage());
        assertEquals(3, this.requests(request -> request.query().containsKey("uploads")));
        assertEquals(3, this.requests(request -> request.method().equals("DELETE")));
        assertEquals(0, this.fake.openUploads());
        assertEquals(Set.of(), this.fake.bucket("reports").keySet());
        assertEquals(0, this.opened.stillOpen());

        assertEquals(4, runner.run(written).get(written));
        assertEquals(Set.of("0", "1", "2", "3"), this.fake.bucket("reports").keySet());
        assertEquals(0, this.fake.openUploads());
        assertEquals(0, this.opened.stillOpen());
    }

    /* The runtime reads that flag after a step fails */
    @Test
    void anInterruptionIsStillKnownAfterTheAbort()
    {
        var thread = Thread.currentThread();
        this.fake.watch(request -> {
            if (request.isPart(2))
                thread.interrupt();
        });
        assertThrows(IOException.class, () -> FlowS3.writeStream(this.s3).transform(new ByteArrayInputStream(new byte[4 * PART]), AT));
        assertTrue(Thread.interrupted());
        assertEquals(0, this.fake.openUploads());
    }

    @ParameterizedTest @EnumSource
    void copiesAndDeletes(Runner runner) throws Exception
    {
        var keys = List.of("a", "a/../b", "/c", "d//e", "f g+h%é&=?#", "i/", "~!*'()", "<k>");
        keys.forEach(key -> this.fake.bucket("incoming").put(key, key.getBytes()));
        var objects = Flow.from(() -> S3Location.of("s3://incoming")).stream(FlowS3.list(this.s3)).setMaxParallelism(4).pipe(S3Entry::location);
        var copied = objects.join(objects.pipe(at -> new S3Location("archive", at.key())), FlowS3.copy(this.s3));
        runner.run(objects.waitFor(copied).sink(FlowS3.delete(this.s3)));

        assertEquals(Set.of(), this.fake.bucket("incoming").keySet());
        assertEquals(keys.stream().collect(Collectors.toMap(key -> key, key -> key)), this.fake.bucket("archive").entrySet().stream().collect(Collectors.toMap(object -> object.getKey(), object -> new String(object.getValue()))));

        /* There is none any more, and that is fine */
        FlowS3.delete(this.s3).load(S3Location.of("s3://incoming/a"));
        assertStartsWith(
            "cannot copy to s3://archive/a from s3://incoming/a: NoSuchKey",
            assertThrows(IOException.class, () -> FlowS3.copy(this.s3).transform(S3Location.of("s3://incoming/a"), S3Location.of("s3://archive/a")))
        );
    }

    @Test
    void whatIsRefusedNamesTheObject()
    {
        this.fake.fail(Fault.FORBIDDEN, _ -> true);
        this.assertNotWritten(FlowS3.write(this.s3), "FORBIDDEN");
        this.assertNotWritten(FlowS3.writeIfAbsent(this.s3), "FORBIDDEN");
        assertStartsWith("cannot delete " + AT + ": FORBIDDEN", assertThrows(IOException.class, () -> FlowS3.delete(this.s3).load(AT)));
    }

    /* Such a request would be about the bucket itself, and deleting one is possible */
    @Test
    void anEmptyKeyIsNotAnObject()
    {
        var bucket = S3Location.of("s3://reports");
        assertThrows(IOException.class, () -> FlowS3.delete(this.s3).load(bucket));
        assertThrows(IOException.class, () -> FlowS3.read(this.s3).transform(bucket));
        assertThrows(IOException.class, () -> FlowS3.readBytes(this.s3).transform(bucket));
        assertThrows(IOException.class, () -> FlowS3.write(this.s3).transform(new byte[1], bucket));
        assertThrows(IOException.class, () -> FlowS3.writeStream(this.s3).transform(new ByteArrayInputStream(new byte[PART]), bucket));
        assertThrows(IOException.class, () -> FlowS3.copy(this.s3).transform(AT, bucket));
        assertThrows(IOException.class, () -> FlowS3.exists(this.s3).transform(bucket));
        assertEquals(0, this.requests(_ -> true));
    }

    /* Some stores refuse what isn't in S3's first API */
    @Test
    void compatibleStores() throws Exception
    {
        /* With an address instead of a name, the client never puts the bucket in the host */
        var endpoint = URI.create(this.fake.endpoint().toString().replace("127.0.0.1", "localhost"));
        try (var compatible = this.fake.signing(FlowS3.compatible(endpoint)).build()) {
            FlowS3.write(compatible).transform("a".getBytes(), AT);
            FlowS3.writeStream(compatible).transform(new ByteArrayInputStream(new byte[PART + 1]), AT);
            FlowS3.readBytes(compatible).transform(AT);
            FlowS3.read(compatible).transform(AT).close();
        }
        assertEquals(7, this.requests(request -> request.bucket().equals("reports") && request.key().equals(AT.key())));
        assertEquals(0, this.requests(request -> request.headers().keySet().stream().anyMatch(name -> name.contains("checksum") || name.equals("x-amz-trailer") || name.equals("x-amz-te"))));
    }

    private void assertNotWritten(BiTransformer<byte[], S3Location, S3Location> step, String reason)
    {
        assertStartsWith("cannot write " + AT + ": " + reason, assertThrows(IOException.class, () -> step.transform(new byte[1], AT)));
    }

    private int requests(Predicate<Request> which)
    {
        return this.fake.requests(which).size();
    }

    private static boolean isPart(Request request)
    {
        return request.query().containsKey("partNumber");
    }

    /**
     * Gives nothing, until its thread is interrupted.
     */
    private static final class Endless extends InputStream
    {
        @Override
        public int read() throws IOException
        {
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
