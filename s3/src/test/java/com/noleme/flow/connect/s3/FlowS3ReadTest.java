package com.noleme.flow.connect.s3;

import com.noleme.flow.Flow;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.FakeS3;
import com.noleme.flow.connect.support.FakeS3.Fault;
import com.noleme.flow.connect.support.Opened;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowS3ReadTest
{
    private static final S3Location AT = S3Location.of("s3://orders/a.json");

    private final Opened opened = new Opened();
    private FakeS3 fake;
    private S3Client s3;

    @BeforeEach
    void start() throws Exception
    {
        this.fake = new FakeS3();
        /* As many connections as items at once: one that isn't given back is missed at once */
        this.s3 = this.fake.builder()
            .httpClientBuilder(Apache5HttpClient.builder().maxConnections(8).connectionAcquisitionTimeout(Duration.ofSeconds(2)))
            .build()
        ;
    }

    @AfterEach
    void stop()
    {
        this.s3.close();
        this.fake.close();
    }

    @ParameterizedTest @EnumSource
    void listsEveryPage(Runner runner) throws Exception
    {
        for (int count : List.of(0, 1, FakeS3.PAGE, 2 * FakeS3.PAGE, 2 * FakeS3.PAGE + 5))
        {
            this.fake.bucket("orders").clear();
            var keys = IntStream.range(0, count).mapToObj(i -> "2026/" + (100 + i)).toList();
            keys.forEach(key -> this.fake.bucket("orders").put(key, new byte[key.length() + count]));
            this.fake.bucket("orders").put("2025/1", new byte[1]);
            this.fake.bucket("orders").put("2027/1", new byte[1]);

            int before = this.listings();
            var entries = Flow.from(() -> S3Location.of("s3://orders/2026/"))
                .stream(FlowS3.list(this.s3)).setMaxParallelism(8)
                .accumulate((Collection<S3Entry> all) -> List.copyOf(all))
                .collect()
            ;
            var expected = keys.stream()
                .map(key -> new S3Entry(new S3Location("orders", key), key.length() + count, Instant.parse("2026-12-23T00:00:00Z")))
                .toList()
            ;
            assertEquals(expected, runner.run(entries).get(entries));
            assertEquals(Math.max(1, Math.ceilDiv(count, FakeS3.PAGE)), this.listings() - before);
        }
    }

    @Test
    void asksForAPageWhenItIsNeeded() throws Exception
    {
        IntStream.range(0, 3 * FakeS3.PAGE).forEach(i -> this.fake.bucket("orders").put("" + (100 + i), new byte[0]));
        var entries = FlowS3.list(this.s3).transform(S3Location.of("s3://orders"));
        for (int i = 0; i < FakeS3.PAGE; i++)
            assertInstanceOf(Next.Item.class, entries.next());
        assertEquals(1, this.listings());
        assertInstanceOf(Next.Item.class, entries.next());
        assertEquals(2, this.listings());
    }

    @ParameterizedTest @EnumSource
    void aPageThatIsRefused(Runner runner) throws Exception
    {
        IntStream.range(0, 2 * FakeS3.PAGE).forEach(i -> this.fake.bucket("orders").put("" + (100 + i), new byte[0]));
        var count = Flow.from(() -> S3Location.of("s3://orders/1")).stream(FlowS3.list(this.s3)).accumulate(Collection::size).collect();
        for (boolean first : List.of(true, false))
        {
            this.fake.fail(Fault.FORBIDDEN, request -> request.query().containsKey("continuation-token") != first);
            assertStartsWith("cannot list s3://orders/1: FORBIDDEN", assertThrows(RunException.class, () -> runner.run(count)).getCause());
        }
        this.fake.recover();
        assertEquals(20, runner.run(count).get(count));
    }

    /* Half of them aren't read to their end, small and large */
    @ParameterizedTest @EnumSource
    void readsManyAtOnce(Runner runner) throws Exception
    {
        IntStream.range(0, 200).forEach(i -> this.fake.bucket("orders").put("" + (1_000 + i), ("" + i % 10).repeat(i % 3 == 0 ? 200_000 : 100).getBytes()));
        var objects = Flow.from(() -> S3Location.of("s3://orders"))
            .stream(FlowS3.list(this.s3)).setMaxParallelism(8)
            .pipe(S3Entry::location)
        ;
        var sizes = objects
            .open(this.opened.counting(FlowS3.read(this.s3)))
            .join(objects, (in, at) -> Integer.parseInt(at.key()) % 2 == 0 ? in.readAllBytes().length : in.read() - '0')
            .accumulate((Collection<Integer> all) -> List.copyOf(all))
            .collect()
        ;
        var expected = IntStream.range(0, 200).map(i -> i % 2 == 1 ? i % 10 : i % 3 == 0 ? 200_000 : 100).boxed().toList();
        assertEquals(expected, runner.run(sizes).get(sizes));
        assertEquals(200, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    @Test
    void closingALargeObjectDropsIt() throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100_000_000]);
        var in = FlowS3.read(this.s3).transform(AT);
        assertEquals(1_000, in.readNBytes(1_000).length);
        in.close();
        in.close();
        /* The server may take a moment to notice */
        while (this.fake.droppedByClient() == 0)
            Thread.sleep(1);
    }

    @Test
    void closingNearTheEndKeepsTheConnection() throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100_000]);
        for (int i = 0; i < 20; i++)
        {
            try (var in = FlowS3.read(this.s3).transform(AT)) {
                assertEquals(50_000, in.readNBytes(50_000).length);
            }
            try (var in = FlowS3.read(this.s3).transform(AT)) {
                assertEquals(100_000, in.readAllBytes().length);
                assertEquals(-1, in.read());
            }
        }
        assertEquals(1, this.fake.connections());
        assertEquals(0, this.fake.droppedByClient());
    }

    @Test
    void readsAsAnyStream() throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[]{1, -1, 3, 4, 5, 6});
        try (var in = FlowS3.read(this.s3).transform(AT)) {
            assertEquals(1, in.read());
            assertEquals(255, in.read());
            assertEquals(2, in.skip(2));
            assertFalse(in.markSupported());
            assertArrayEquals(new byte[]{5, 6}, in.readAllBytes());
            assertEquals(-1, in.read());
        }
    }

    @ParameterizedTest @EnumSource
    void aConnectionThatDrops(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100_000]);
        this.fake.fail(Fault.CUT, _ -> true);
        var read = Flow.from(() -> AT).open(this.opened.counting(FlowS3.read(this.s3))).pipe(InputStream::readAllBytes).collect();
        assertStartsWith("cannot read s3://orders/a.json: Premature end", assertThrows(RunException.class, () -> runner.run(read)).getCause());

        this.fake.recover();
        assertEquals(100_000, runner.run(read).get(read).length);
        assertEquals(2, this.opened.total());
        assertEquals(0, this.opened.stillOpen());
    }

    /* A flow that has what it needs doesn't fail for the rest */
    @Test
    void aConnectionThatDropsAfterWhatIsRead() throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100_000]);
        this.fake.fail(Fault.CUT, _ -> true);
        for (int i = 0; i < 20; i++)
        {
            try (var in = FlowS3.read(this.s3).transform(AT)) {
                assertEquals(49_000, in.readNBytes(49_000).length);
            }
        }
    }

    @Test
    void anObjectThatIsCorrupt() throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100]);
        this.fake.fail(Fault.CORRUPT, _ -> true);
        /* Whether or not it is asked for more than it holds */
        for (int read : List.of(100, 101))
        {
            try (var in = FlowS3.read(this.s3).transform(AT)) {
                assertStartsWith("cannot read s3://orders/a.json: ", assertThrows(IOException.class, () -> in.readNBytes(read)));
            }
        }
        /* What knows the size may stop right there, where readNBytes reads once more */
        try (var in = FlowS3.read(this.s3).transform(AT)) {
            assertStartsWith("cannot read s3://orders/a.json: ", assertThrows(IOException.class, () -> new DataInputStream(in).readFully(new byte[100])));
        }
        try (var in = FlowS3.read(this.s3).transform(AT)) {
            assertEquals(10, in.readNBytes(10).length);
        }
        assertStartsWith("cannot read s3://orders/a.json: ", assertThrows(IOException.class, () -> FlowS3.readBytes(this.s3).transform(AT)));
    }

    /* The client drops an object that isn't read within a minute, unless it is told not to */
    @Test
    void anObjectThatWaitsBeforeItIsRead() throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100]);
        var responses = new ArrayList<ResponseInputStream<?>>();
        var spied = (S3Client) Proxy.newProxyInstance(this.getClass().getClassLoader(), new Class<?>[]{S3Client.class}, (_, method, arguments) -> {
            var result = method.invoke(this.s3, arguments);
            if (result instanceof ResponseInputStream<?> response)
                responses.add(response);
            return result;
        });
        FlowS3.read(spied).transform(AT).close();
        assertEquals(1, responses.size());
        assertFalse(responses.getFirst().hasTimeoutTask());
    }

    @ParameterizedTest @EnumSource
    void aSmallObjectIsReadAgain(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100_000]);
        var requests = new AtomicInteger();
        this.fake.fail(Fault.CUT, _ -> requests.incrementAndGet() == 1);
        var read = Flow.from(() -> AT).pipe(FlowS3.readBytes(this.s3)).collect();
        assertEquals(100_000, runner.run(read).get(read).length);
        assertEquals(2, requests.get());
    }

    @ParameterizedTest @EnumSource
    void whatIsRefusedNamesTheObject(Runner runner)
    {
        for (var step : List.of(FlowS3.read(this.s3), FlowS3.readBytes(this.s3)))
        {
            var failure = assertThrows(RunException.class, () -> runner.run(Flow.from(() -> AT).pipe(step))).getCause();
            assertStartsWith("cannot read s3://orders/a.json: NoSuchKey", failure);
            assertInstanceOf(NoSuchKeyException.class, failure.getCause());
        }
    }

    @ParameterizedTest @EnumSource
    void tellsWhatExists(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("a.json", new byte[100]);
        var others = List.of(S3Location.of("s3://orders/b"), S3Location.of("s3://none/b"));
        var missing = Flow.stream(() -> stream(List.of(AT, others.getFirst(), others.getLast())))
            .interruptIf(FlowS3.exists(this.s3))
            .accumulate((Collection<S3Location> all) -> List.copyOf(all))
            .collect()
        ;
        assertEquals(others, runner.run(missing).get(missing));

        this.fake.fail(Fault.FORBIDDEN, _ -> true);
        var failure = assertThrows(RunException.class, () -> runner.run(missing)).getCause();
        assertInstanceOf(IOException.class, failure);
        assertStartsWith("cannot look up s3://orders/a.json: ", failure);
    }

    private int listings()
    {
        return this.fake.requests(request -> request.query().containsKey("list-type")).size();
    }

    static <T> Generator<T> stream(List<T> items)
    {
        var iterator = items.iterator();
        return () -> iterator.hasNext() ? Next.item(iterator.next()) : Next.end();
    }

    static void assertStartsWith(String expected, Throwable failure)
    {
        assertInstanceOf(IOException.class, failure);
        assertTrue(failure.getMessage().startsWith(expected), failure.getMessage());
    }
}
