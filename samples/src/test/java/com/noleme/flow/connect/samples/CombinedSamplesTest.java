package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.agent.Agent;
import com.noleme.flow.connect.agent.model.AgentConversation;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.AgentQuestion;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.FakeS3;
import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.node.Node;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.sqlite.SQLiteDataSource;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.noleme.flow.connect.samples.Orders.A;
import static com.noleme.flow.connect.samples.Orders.B;
import static com.noleme.flow.connect.samples.Orders.C;
import static com.noleme.flow.connect.samples.Orders.TOTALS;
import static com.noleme.flow.connect.samples.Orders.connect;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CombinedSamplesTest
{
    private final HttpClient client = HttpClient.newHttpClient();
    private FakeS3 fake;
    private FakeWeb web;
    private S3Client s3;
    private SQLiteDataSource database;
    @TempDir
    private Path dir;

    @BeforeEach
    void start() throws Exception
    {
        this.fake = new FakeS3();
        this.web = new FakeWeb();
        this.s3 = this.fake.builder().build();
        this.database = new SQLiteDataSource();
        this.database.setUrl("jdbc:sqlite:" + this.dir.resolve("db"));
        try (var connection = this.database.getConnection(); var statement = connection.createStatement()) {
            statement.execute("create table orders (id text primary key not null, customer text, amount integer, at text)");
        }
    }

    @AfterEach
    void stop()
    {
        this.s3.close();
        this.client.close();
        this.fake.close();
        this.web.close();
    }

    @ParameterizedTest @EnumSource
    void topicToBucket(Runner runner) throws Exception
    {
        var broker = new Broker().topic("orders", 1);
        for (var order : List.of(A, B, C))
            broker.send("orders", 0, order.at(), new String(Orders.json(order)));
        this.runUntilCommitted(runner, broker, CombinedSamples.topicToBucket(connect(broker), this.s3));
        /* The last hour isn't over: its order is left to the next run */
        assertEquals(Set.of("2026-12-23T08:00:00Z.json.gz"), this.fake.bucket("orders").keySet());
        assertArrayEquals(Orders.gzip(A, B), this.fake.bucket("orders").firstEntry().getValue());
        assertEquals(2, broker.committed("orders"));
    }

    @ParameterizedTest @EnumSource
    void hourlyTables(Runner runner) throws Exception
    {
        var broker = new Broker().topic("orders", 1);
        for (var order : List.of(A, B, C))
            broker.send("orders", 0, order.at(), new String(Orders.json(order)));
        runner.run(CombinedSamples.hourlyTables(connect(broker), this.s3));
        assertEquals("customer,total,largest\nada,1500,1500\nbob,200,200\n", this.fake.text("reports", "2026-12-23T08:00:00Z.csv").replace("\r\n", "\n"));
        assertEquals(2, broker.committed("orders"));
    }

    @ParameterizedTest @EnumSource
    void bucketToDatabaseAndBack(Runner runner) throws Exception
    {
        this.fake.bucket("orders").put("2026/12/1", Orders.gzip(A, B));
        this.fake.bucket("orders").put("2026/12/2", Orders.gzip(C));
        runner.run(CombinedSamples.bucketToDatabase(this.s3, this.database));
        var total = JdbcSamples.streamRows(this.database);
        assertEquals(3_700L, runner.run(total).get(total));
        var export = CombinedSamples.databaseToBucket(this.database, this.dir, this.s3);
        assertEquals("s3://exports/orders.jsonl.gz", runner.run(export).get(export).toString());
    }

    @ParameterizedTest @EnumSource
    void keepTheResponse(Runner runner) throws Exception
    {
        var csv = "customer,amount\nada,1\nada,2\n";
        runner.run(CombinedSamples.keepTheResponse(this.client, this.web.put("/csv", csv.getBytes()), this.s3));
        assertEquals(csv, this.fake.text("raw", "orders.csv"));
        assertEquals("customer,total\nada,3\n", this.fake.text("reports", "orders.csv").replace("\r\n", "\n"));
    }

    @ParameterizedTest @EnumSource
    void sameSteps(Runner runner) throws Exception
    {
        var content = Orders.json(List.of(A, B, C));
        this.fake.bucket("orders").put("today.json", content);
        var counts = CombinedSamples.sameSteps(Files.write(this.dir.resolve("orders"), content), this.s3, this.client, this.web.put("/orders", content), content);
        var output = runner.run(counts.toArray(Node[]::new));
        for (var count : counts)
            assertEquals(2, output.get(count));
    }

    @ParameterizedTest @EnumSource
    void archives(Runner runner) throws Exception
    {
        var zip = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(zip)) {
            for (var file : java.util.Map.of("orders/a.json", Orders.json(List.of(A, B)), "orders/b.json", Orders.json(List.of(C)), "readme.txt", new byte[3]).entrySet())
            {
                out.putNextEntry(new ZipEntry(file.getKey()));
                out.write(file.getValue());
            }
        }
        var totals = ArchiveSamples.zipOverHttp(this.client, this.web.put("/orders.zip", zip.toByteArray()));
        assertEquals(TOTALS, runner.run(totals).get(totals));

        var tar = this.dir.resolve("orders.tar.gz");
        try (var out = new TarArchiveOutputStream(new GZIPOutputStream(Files.newOutputStream(tar)))) {
            var entry = new TarArchiveEntry("orders/a.txt");
            entry.setSize(5);
            out.putArchiveEntry(entry);
            out.write("hello".getBytes());
            out.closeArchiveEntry();
        }
        runner.run(ArchiveSamples.tarToBucket(tar, this.s3));
        assertEquals("hello", this.fake.text("unpacked", "orders/a.txt"));
    }

    @ParameterizedTest @EnumSource
    void fromDatabase(Runner runner) throws Exception
    {
        runner.run(JdbcSamples.allOrNothing(Files.write(this.dir.resolve("orders"), Orders.lines(A, B)), this.database));
        var table = DflibSamples.fromDatabase(this.database);
        assertEquals(2, runner.run(table).get(table).height());

        var any = DflibSamples.anyQuery(this.database, "select customer as who, amount from orders order by id");
        assertEquals(List.of("who", "amount"), List.of(runner.run(any).get(any).getColumnsIndex().toArray()));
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

    @ParameterizedTest @EnumSource
    void jobs(Runner runner) throws Exception
    {
        this.web.put("/", "<a href='/jobs/1'>One</a><a href='/jobs/2'>Two</a><a href='/about'>About</a>");
        this.web.put("/jobs/1", "<h1>Potter</h1><p>In Lyon, 31 k€ a year");
        this.web.put("/jobs/2", "<p>This job was filled");
        var agent = new Agent((Answering) question -> question.message().contains("Potter")
            ? "{\"title\":\"Potter\",\"city\":\"Lyon\",\"salary\":31000}"
            : "{\"title\":null,\"city\":null,\"salary\":null}"
        );
        var written = CombinedSamples.jobs(this.web.uri("/"), agent, this.dir.resolve("jobs.csv"));
        assertEquals("title,city,salary\nPotter,Lyon,31000\n", Files.readString(runner.run(written).get(written)).replace("\r\n", "\n"));
    }

    /** Stands for a provider: what it answers is told by the test. */
    private interface Answering extends AgentModel
    {
        @Override
        String answer(AgentQuestion question);

        @Override
        default AgentConversation begin()
        {
            throw new UnsupportedOperationException("a flow has no conversations");
        }

        @Override
        default void close() {}
    }
}
