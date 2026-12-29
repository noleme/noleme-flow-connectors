package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.commons.slice.CommonsSkipDone;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.commons.slice.FilesOpenAll;
import com.noleme.flow.connect.commons.slice.FilesSaveAll;
import com.noleme.flow.connect.commons.slice.FilesWriteLines;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.connect.s3.slice.S3MoveObjects;
import com.noleme.flow.connect.s3.slice.S3OpenObjects;
import com.noleme.flow.connect.s3.slice.S3SaveObjects;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.FakeS3;
import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.node.Node;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.dflib.csv.Csv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.sqlite.SQLiteDataSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static com.noleme.flow.connect.samples.Orders.C;
import static com.noleme.flow.connect.samples.Orders.connect;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SliceSamplesTest
{
    private FakeS3 fake;
    private S3Client s3;
    private final AtomicInteger openConnections = new AtomicInteger();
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

    /* A directory to a bucket, then to another directory: the same files, whatever their names */
    @ParameterizedTest @EnumSource
    void thereAndBack(Runner runner) throws Exception
    {
        var from = this.dir.resolve("from");
        var names = new TreeSet<>(Set.of("a.txt", "2026/12/é b.txt", "2026/11/c", "empty"));
        for (int i = 0; i < 20; i++)
            names.add("many/" + i);
        for (var name : names)
        {
            Files.createDirectories(from.resolve(name).getParent());
            Files.writeString(from.resolve(name), name.equals("empty") ? "" : "in " + name);
        }
        runner.run(SliceSamples.upload(from, this.s3));
        assertEquals(names, this.fake.bucket("backup").keySet());

        /* What some tools create for a directory */
        this.fake.bucket("backup").put("many/", new byte[0]);
        var to = this.dir.resolve("to");
        var files = SliceSamples.download(this.s3, to);
        assertEquals(names.size(), runner.run(files).get(files).size());
        for (var name : names)
            assertArrayEquals(Files.readAllBytes(from.resolve(name)), Files.readAllBytes(to.resolve(name)), name);
    }

    @ParameterizedTest @EnumSource
    void namesAreRelative(Runner runner) throws Exception
    {
        for (var key : List.of("2026/1/a", "2026/12/b", "2027/c"))
            this.fake.bucket("x").put(key, key.getBytes());
        for (var expected : Map.of("s3://x", Set.of("2026/1/a", "2026/12/b", "2027/c"), "s3://x/2026/", Set.of("1/a", "12/b"), "s3://x/2026/1", Set.of("1/a", "12/b"), "s3://x/2026/12/", Set.of("b")).entrySet())
        {
            var names = Flow.from(() -> S3Location.of(expected.getKey())).pipe(new S3OpenObjects(this.s3, 2)).name().accumulate().collect();
            assertEquals(expected.getValue(), Set.copyOf(runner.run(names).get(names)));
        }
        assertThrows(IllegalArgumentException.class, () -> new S3SaveObjects(this.s3, S3Location.of("s3://x/2026")));
    }

    @ParameterizedTest @EnumSource
    void aNameThatLeadsOut(Runner runner) throws Exception
    {
        var in = Files.createDirectory(this.dir.resolve("in"));
        var out = new Contents(Flow.from(() -> "../out.txt"), Flow.open(() -> (InputStream) new ByteArrayInputStream(new byte[1]))).pipe(new FilesSaveAll(in));
        assertThrows(RunException.class, () -> runner.run(out));
        assertEquals(Set.of("in"), this.names(this.dir));
    }

    @ParameterizedTest @EnumSource
    void filesAreClosed(Runner runner) throws Exception
    {
        for (int i = 0; i < 10; i++)
            Files.writeString(this.dir.resolve("" + i), "x");
        var opened = new ConcurrentLinkedQueue<InputStream>();
        runner.run(Flow.from(() -> this.dir).pipe(new FilesOpenAll("*", 4)).content().sink(opened::add));
        assertEquals(10, opened.size());
        for (var file : opened)
            assertThrows(IOException.class, file::read);
    }

    @ParameterizedTest @EnumSource
    void underAPrefix(Runner runner) throws Exception
    {
        Files.writeString(this.dir.resolve("a"), "x");
        runner.run(Flow.from(() -> this.dir).pipe(new FilesOpenAll("*", 4)).pipe(new S3SaveObjects(this.s3, S3Location.of("s3://x/2026/12/"))));
        assertEquals(Set.of("2026/12/a"), this.fake.bucket("x").keySet());
    }

    /* What comes after a move finds nothing where the object was */
    @ParameterizedTest @EnumSource
    void moved(Runner runner) throws Exception
    {
        this.fake.bucket("x").put("a", "a".getBytes());
        var left = Flow.from(() -> S3Location.of("s3://x/a"))
            .pipe(new S3MoveObjects(this.s3, _ -> S3Location.of("s3://x/b")))
            .pipe(to -> to.key() + " of " + this.fake.bucket("x").keySet())
            .collect()
        ;
        assertEquals("b of [b]", runner.run(left).get(left));
    }

    @ParameterizedTest @EnumSource
    void unpack(Runner runner) throws Exception
    {
        var bytes = new ByteArrayOutputStream();
        try (var tar = new TarArchiveOutputStream(bytes)) {
            for (var name : List.of("a.txt", "b/c.txt"))
            {
                var entry = new TarArchiveEntry(name);
                entry.setSize(name.length());
                tar.putArchiveEntry(entry);
                tar.write(name.getBytes());
                tar.closeArchiveEntry();
            }
        }
        var archive = Files.write(this.dir.resolve("a.tar.gz"), FlowGzip.compress().transform(bytes.toByteArray()));
        runner.run(SliceSamples.unpack(archive, this.s3));
        assertEquals("a.txt", this.fake.text("unpacked", "a.txt"));
        assertEquals("b/c.txt", this.fake.text("unpacked", "b/c.txt"));
    }

    @ParameterizedTest @EnumSource
    void downloads(Runner runner) throws Exception
    {
        try (var web = new FakeWeb(); var client = HttpClient.newHttpClient()) {
            var uris = List.of(web.put("/a/1.txt", "one".getBytes()), web.uri("/missing"), web.put("/2.txt", "two".getBytes()));
            var files = SliceSamples.downloads(client, uris, this.dir);
            assertEquals(List.of(this.dir.resolve("a/1.txt"), this.dir.resolve("2.txt")), List.copyOf(runner.run(files).get(files)));
            assertEquals("one", Files.readString(this.dir.resolve("a/1.txt")));
        }
    }

    @ParameterizedTest @EnumSource
    void filterLargeFile(Runner runner) throws Exception
    {
        var orders = Files.write(this.dir.resolve("orders"), Orders.lines(A, B, C));
        var large = SliceSamples.filterLargeFile(orders, this.dir.resolve("large.gz"));
        var path = runner.run(large).get(large);
        try (var in = FlowGzip.decompress().transform(Files.newInputStream(path))) {
            assertEquals(Set.of(new String(Orders.json(A)), new String(Orders.json(C))), Set.of(new String(in.readAllBytes()).split("\n")));
        }
        var before = Files.readAllBytes(path);

        /* A failure halfway leaves the previous file, and nothing else */
        Files.writeString(orders, new String(Orders.lines(A, B, C)) + "\n{\"id\":");
        assertThrows(RunException.class, () -> runner.run(large));
        assertArrayEquals(before, Files.readAllBytes(path));
        assertEquals(Set.of("orders", "large.gz"), this.names(this.dir));
    }

    @ParameterizedTest @EnumSource
    void noLines(Runner runner) throws Exception
    {
        var file = Flow.stream(() -> new IterableGenerator<>(List.<byte[]>of())).pipe(new FilesWriteLines(Flow.from(() -> this.dir.resolve("none")))).collect();
        assertEquals(0, Files.size(runner.run(file).get(file)));
    }

    @ParameterizedTest @EnumSource
    void tableToObject(Runner runner) throws Exception
    {
        var scratch = Files.createDirectory(this.dir.resolve("scratch"));
        var object = SliceSamples.tableToObject(this.database(A, B, C), scratch, this.s3);
        assertEquals("s3://exports/orders.jsonl.gz", runner.run(object).get(object).toString());
        try (var in = FlowGzip.decompress().transform(new ByteArrayInputStream(this.fake.bucket("exports").get("orders.jsonl.gz")))) {
            assertEquals(3, new String(in.readAllBytes()).lines().count());
        }
        assertEquals(Set.of(), this.names(scratch));
        assertEquals(0, this.openConnections.get());
    }

    @ParameterizedTest @EnumSource
    void filePerCustomer(Runner runner) throws Exception
    {
        var files = SliceSamples.filePerCustomer(this.database(A, B, C), List.of("ada", "bob", "eve"), this.dir.resolve("out"));
        assertEquals(3, runner.run(files).get(files).size());
        assertEquals(new String(Orders.lines(A, C)) + "\n", Files.readString(this.dir.resolve("out/ada.jsonl")));
        assertEquals(new String(Orders.lines(B)) + "\n", Files.readString(this.dir.resolve("out/bob.jsonl")));
        assertEquals("", Files.readString(this.dir.resolve("out/eve.jsonl")));
        assertEquals(Set.of("ada.jsonl", "bob.jsonl", "eve.jsonl"), this.names(this.dir.resolve("out")));
        assertEquals(0, this.openConnections.get());
    }

    @ParameterizedTest @EnumSource
    void onlyNewOnes(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("2026/1.json.gz", Orders.gzip(A));
        this.fake.bucket("orders").put("2026/2.json.gz", Orders.gzip(B));
        this.fake.bucket("totals").put("2026/1.json", new byte[0]);
        var done = SliceSamples.onlyNewOnes(this.s3);
        assertEquals(List.of(S3Location.of("s3://totals/2026/2.json")), List.copyOf(runner.run(done).get(done)));
        assertEquals("{\"bob\":200}", this.fake.text("totals", "2026/2.json"));
        assertEquals(0, this.fake.requests(request -> request.method().equals("GET") && request.key().equals("2026/1.json.gz")).size());
        assertEquals(List.of(), List.copyOf(runner.run(done).get(done)));
    }

    /* On files too */
    @ParameterizedTest @EnumSource
    void skipDoneOnFiles(Runner runner) throws Exception
    {
        Files.createFile(this.dir.resolve("a.done"));
        var todo = Flow.stream(() -> new IterableGenerator<>(List.of("a", "b"))).pipe(new CommonsSkipDone<String, Path>(name -> this.dir.resolve(name + ".done"), Files::exists));
        var left = todo.source().join(todo.target(), (name, target) -> name + " to " + target.getFileName()).accumulate().collect();
        assertEquals(List.of("b to b.done"), List.copyOf(runner.run(left).get(left)));
    }

    @ParameterizedTest @EnumSource
    void archiveOnceDone(Runner runner) throws Exception
    {
        this.fake.bucket("incoming").put("a b/é.txt", "a".getBytes());
        runner.run(SliceSamples.archiveOnceDone(this.s3, this.dir));
        assertEquals("a", Files.readString(this.dir.resolve("a b/é.txt")));
        assertEquals("a", this.fake.text("archive", "a b/é.txt"));
        assertTrue(this.fake.bucket("incoming").isEmpty());
    }

    /* Nothing is lost if the copy fails, nor if an object would be moved to itself */
    @ParameterizedTest @EnumSource
    void moveFails(Runner runner)
    {
        this.fake.bucket("x").put("a", "a".getBytes());
        assertThrows(RunException.class, () -> runner.run(Flow.from(() -> S3Location.of("s3://x/a")).pipe(new S3MoveObjects(this.s3, from -> from))));
        assertEquals("a", this.fake.text("x", "a"));

        this.fake.fail(FakeS3.Fault.REFUSED, request -> request.method().equals("PUT"));
        assertThrows(RunException.class, () -> runner.run(Flow.from(() -> S3Location.of("s3://x/a")).pipe(new S3MoveObjects(this.s3, _ -> S3Location.of("s3://x/b")))));
        assertEquals("a", this.fake.text("x", "a"));
    }

    @ParameterizedTest @EnumSource
    void topicToBucket(Runner runner) throws Exception
    {
        var broker = new Broker().topic("orders", 1);
        for (var order : List.of(A, B, C))
            broker.send("orders", 0, order.at(), new String(Orders.json(order)));
        this.runUntilCommitted(runner, broker, SliceSamples.topicToBucket(connect(broker), this.s3));
        /* The last hour isn't over: its order is left to the next run */
        assertEquals(Set.of("2026-12-23T08:00:00Z.json.gz"), this.fake.bucket("orders").keySet());
        assertArrayEquals(Orders.gzip(A, B), this.fake.bucket("orders").firstEntry().getValue());
        assertEquals(2, broker.committed("orders"));
    }

    @ParameterizedTest @EnumSource
    void oneTable(Runner runner) throws Exception
    {
        for (var csv : Map.of("lyon.csv", "id,amount\n1,10\n2,20\n", "paris.csv", "amount,id\n30,3\n").entrySet())
        {
            this.fake.bucket("sales").put("2026/" + csv.getKey(), csv.getValue().getBytes());
            Files.writeString(this.dir.resolve(csv.getKey()), csv.getValue());
        }
        var table = SliceSamples.oneTable(this.s3);
        var expected = "id,amount,shop\n1,10,lyon.csv\n2,20,lyon.csv\n3,30,paris.csv\n";
        assertEquals(expected, runner.run(table).get(table).write().toString("csv").replace("\r", ""));

        var frame = DflibSamples.directory(this.dir);
        assertEquals(expected, Csv.saver().saveToString(runner.run(frame).get(frame)).replace("\r", ""));

        /* A column that isn't everywhere: both libraries would leave out something */
        for (var csv : List.of("id,amount,note\n4,40,x\n", "id,amount\n".replace("id", "ref") + "4,40\n"))
        {
            this.fake.bucket("sales").put("2026/nice.csv", csv.getBytes());
            Files.writeString(this.dir.resolve("nice.csv"), csv);
            for (var node : List.<Node>of(SliceSamples.oneTable(this.s3), DflibSamples.directory(this.dir)))
            {
                var failure = assertThrows(RunException.class, () -> runner.run(node));
                assertTrue(failure.getMessage().contains("nice.csv has columns "), failure.getMessage());
            }
        }
    }

    @ParameterizedTest @EnumSource
    void noTable(Runner runner) throws Exception
    {
        var table = SliceSamples.oneTable(this.s3);
        assertEquals(0, runner.run(table).get(table).rowCount());
        var frame = DflibSamples.directory(this.dir);
        assertEquals(0, runner.run(frame).get(frame).height());
    }

    /* A connection that drops: no part of a file is left */
    @ParameterizedTest @EnumSource
    void broken(Runner runner) throws Exception
    {
        var dropped = new InputStream()
        {
            private int left = 100_000;

            @Override
            public int read() throws IOException
            {
                if (this.left-- <= 0)
                    throw new IOException("connection reset");
                return 'x';
            }
        };
        var file = new Contents(Flow.from(() -> "a"), Flow.open(() -> (InputStream) dropped)).pipe(new FilesSaveAll(this.dir));
        assertThrows(RunException.class, () -> runner.run(file));
        assertEquals(Set.of(), this.names(this.dir));
    }

    private Set<String> names(Path directory) throws IOException
    {
        try (var files = Files.list(directory)) {
            return new TreeSet<>(files.map(file -> file.getFileName().toString()).toList());
        }
    }

    /* Counts the connections that are open */
    private DataSource database(Order... orders) throws Exception
    {
        var sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite:" + this.dir.resolve("orders.db"));
        try (var connection = sqlite.getConnection(); var statement = connection.createStatement()) {
            statement.execute("create table orders (id text primary key not null, customer text, amount integer, at text)");
        }
        var saved = Files.write(this.dir.resolve("saved"), Orders.lines(orders));
        Runner.SERIAL.run(JdbcSamples.allOrNothing(saved, sqlite));
        Files.delete(saved);

        return (DataSource) Proxy.newProxyInstance(this.getClass().getClassLoader(), new Class<?>[] {DataSource.class}, (_, method, args) -> {
            var result = method.invoke(sqlite, args);
            if (!(result instanceof Connection connection))
                return result;
            this.openConnections.incrementAndGet();
            return Proxy.newProxyInstance(this.getClass().getClassLoader(), new Class<?>[] {Connection.class}, (_, called, with) -> {
                if (called.getName().equals("close"))
                    this.openConnections.decrementAndGet();
                return called.invoke(connection, with);
            });
        });
    }

    private void runUntilCommitted(Runner runner, Broker broker, Node... nodes) throws Exception
    {
        var run = Thread.ofVirtual().start(() -> {
            try {
                runner.run(nodes);
            }
            catch (Exception _) {
                /* It is interrupted below */
            }
        });
        while (broker.committed("orders") < 2 && run.isAlive())
            Thread.sleep(5);
        run.interrupt();
        run.join();
    }
}
