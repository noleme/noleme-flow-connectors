package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.connect.support.FakeS3;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static com.noleme.flow.connect.samples.Orders.C;
import static com.noleme.flow.connect.samples.Orders.TOTALS;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class S3SamplesTest
{
    private FakeS3 fake;
    private S3Client s3;
    @TempDir
    private Path dir;

    @BeforeEach
    void start() throws Exception
    {
        this.fake = new FakeS3();
        this.s3 = S3Samples.client(this.fake.endpoint(), StaticCredentialsProvider.create(AwsBasicCredentials.create("key", "secret")));
    }

    @AfterEach
    void stop()
    {
        this.s3.close();
        this.fake.close();
    }

    @ParameterizedTest @EnumSource
    void oneObject(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("2026/12/23.json.gz", Orders.gzip(A, B, C));
        var totals = S3Samples.oneObject(this.s3);
        assertEquals(TOTALS, runner.run(totals).get(totals));

        this.fake.bucket("orders").clear();
        var failure = assertThrows(RunException.class, () -> runner.run(totals));
        assertTrue(failure.getMessage().contains("cannot read s3://orders/2026/12/23.json.gz: "), failure.getMessage());
    }

    @ParameterizedTest @EnumSource
    void smallObject(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("last.json", Orders.json(A));
        var order = S3Samples.smallObject(this.s3);
        assertEquals(A, runner.run(order).get(order));
    }

    @ParameterizedTest @EnumSource
    void wholePrefix(Runner runner) throws Exception
    {
        for (int i = 0; i < 25; i++)
            this.fake.bucket("orders").put("2026/12/" + i + ".json.gz", Orders.gzip(A, B, C));
        this.fake.bucket("orders").put("2026/11/1.json.gz", Orders.gzip(A));
        var at = S3Samples.wholePrefix(this.s3);
        assertEquals("s3://reports/2026-12.json", runner.run(at).get(at).toString());
        assertEquals("{\"ada\":87500,\"bob\":5000}", this.fake.text("reports", "2026-12.json"));
        assertEquals(3, this.fake.requests(request -> request.query().containsKey("list-type")).size());
    }

    @ParameterizedTest @EnumSource
    void uploadThenDownload(Runner runner) throws Exception
    {
        Files.createDirectories(this.dir.resolve("up/sub"));
        Files.writeString(this.dir.resolve("up/a.txt"), "a");
        Files.createFile(this.dir.resolve("up/empty"));
        Files.write(this.dir.resolve("up/sub/large"), new byte[40_000_000]);
        runner.run(S3Samples.upload(this.s3, this.dir.resolve("up")));
        assertEquals(Set.of("a.txt", "empty", "sub/large"), this.fake.bucket("backup").keySet());
        assertEquals(40_000_000, this.fake.bucket("backup").get("sub/large").length);
        assertEquals(3, this.fake.requests(request -> request.query().containsKey("partNumber")).size());

        this.fake.bucket("backup").put("directory/", new byte[0]);
        runner.run(S3Samples.download(this.s3, this.dir.resolve("down")));
        assertEquals("a", Files.readString(this.dir.resolve("down/a.txt")));
        assertEquals(0, Files.size(this.dir.resolve("down/empty")));
        assertEquals(40_000_000, Files.size(this.dir.resolve("down/sub/large")));
    }

    @ParameterizedTest @EnumSource
    void onlyNewOnes(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("2026/1.json.gz", Orders.gzip(A));
        this.fake.bucket("orders").put("2026/2.json.gz", Orders.gzip(B));
        this.fake.bucket("totals").put("2026/1.json", new byte[0]);
        var done = S3Samples.onlyNewOnes(this.s3);
        assertEquals(List.of(S3Location.of("s3://totals/2026/2.json")), List.copyOf(runner.run(done).get(done)));
        assertEquals("{\"bob\":200}", this.fake.text("totals", "2026/2.json"));
        assertEquals(0, this.fake.requests(request -> request.method().equals("GET") && request.key().equals("2026/1.json.gz")).size());
    }

    @ParameterizedTest @EnumSource
    void moveOnceDone(Runner runner) throws Exception
    {
        this.fake.bucket("incoming").put("a b/é.txt", "a".getBytes());
        runner.run(S3Samples.moveOnceDone(this.s3, this.dir));
        assertEquals("a", Files.readString(this.dir.resolve("a b/é.txt")));
        assertEquals("a", this.fake.text("archive", "a b/é.txt"));
        assertTrue(this.fake.bucket("incoming").isEmpty());
    }

    @ParameterizedTest @EnumSource
    void betweenStores(Runner runner) throws Exception
    {
        try (var other = new FakeS3(); var to = other.builder().build()) {
            this.fake.bucket("orders").put("2026/1", "one".getBytes());
            runner.run(S3Samples.betweenStores(this.s3, to));
            assertEquals("one", other.text("orders", "2026/1"));
        }
    }

    @ParameterizedTest @EnumSource
    void largeResult(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("2026/all.json.gz", Orders.gzip(A, B, C));
        runner.run(S3Samples.largeResult(this.s3, this.dir));
        try (var in = new java.util.zip.GZIPInputStream(new ByteArrayInputStream(this.fake.bucket("reports").get("large.csv.gz")))) {
            assertEquals(List.of("1,1500", "2,200", "3,2000"), new String(in.readAllBytes()).lines().sorted().toList());
        }
        assertEquals(0, Files.list(this.dir).count());
    }

    @ParameterizedTest @EnumSource
    void hourlyObjects(Runner runner) throws Exception
    {
        this.fake.bucket("hours").put("2026-12-23T08:00:00Z.json.gz", "previous".getBytes());
        runner.run(S3Samples.hourlyObjects(this.s3, Flow.stream(() -> new IterableGenerator<>(List.of(A, B, C)))));
        assertEquals("previous", this.fake.text("hours", "2026-12-23T08:00:00Z.json.gz"));
        assertArrayEquals(Orders.gzip(C), this.fake.bucket("hours").get("2026-12-23T09:00:00Z.json.gz"));
    }

    @ParameterizedTest @EnumSource
    void cleanUp(Runner runner) throws Exception
    {
        this.fake.bucket("scratch").put("a", new byte[1]);
        runner.run(S3Samples.cleanUp(this.s3, Instant.parse("2026-12-22T00:00:00Z")));
        assertEquals(1, this.fake.bucket("scratch").size());
        runner.run(S3Samples.cleanUp(this.s3, Instant.parse("2026-12-24T00:00:00Z")));
        assertTrue(this.fake.bucket("scratch").isEmpty());
    }

    @ParameterizedTest @EnumSource
    void ownRequest(Runner runner) throws Exception
    {
        runner.run(S3Samples.ownRequest(this.s3, Map.of("ada", 1L)));
        assertEquals("application/json", this.fake.requests(_ -> true).getLast().headers().get("content-type"));
    }

    @ParameterizedTest @EnumSource
    void withSlice(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("2026/12/1", Orders.gzip(A, B));
        this.fake.bucket("orders").put("2026/12/2", Orders.gzip(C));
        var count = S3Samples.withSlice(this.s3);
        assertEquals(3, runner.run(count).get(count));
    }

    /* A stream that drops midway: the parts sent so far are deleted, and there is no object */
    @ParameterizedTest @EnumSource
    void aFailedUploadLeavesNothing(Runner runner)
    {
        var upload = Flow.open(() -> dropping(20_000_000)).join(Flow.from(() -> S3Location.of("s3://b/large")), FlowS3.writeStream(this.s3));
        assertThrows(RunException.class, () -> runner.run(upload));
        assertEquals(0, this.fake.openUploads());
        assertNull(this.fake.bucket("b").get("large"));
        assertEquals(1, this.fake.requests(request -> request.query().containsKey("partNumber")).size());
    }

    @Test
    void anInterruptedUploadLeavesNothing()
    {
        var thread = Thread.currentThread();
        this.fake.watch(request -> {
            if ("2".equals(request.query().get("partNumber")))
                thread.interrupt();
        });
        assertThrows(Exception.class, () -> FlowS3.writeStream(this.s3).transform(new ByteArrayInputStream(new byte[60_000_000]), S3Location.of("s3://b/large")));
        assertTrue(Thread.interrupted());
        assertEquals(0, this.fake.openUploads());
    }

    @Test
    void whatIsRefusedNamesTheObject()
    {
        this.fake.fail(FakeS3.Fault.REFUSED, request -> request.method().equals("PUT"));
        var failure = assertThrows(IOException.class, () -> FlowS3.write(this.s3).transform(new byte[1], S3Location.of("s3://b/k")));
        assertTrue(failure.getMessage().startsWith("cannot write s3://b/k: "), failure.getMessage());
    }

    private static InputStream dropping(int after)
    {
        return new InputStream() {
            private int read;

            @Override
            public int read() throws IOException
            {
                if (this.read++ >= after)
                    throw new IOException("dropped");
                return 0;
            }
        };
    }
}
