package com.noleme.flow.playground.sample;

import com.noleme.flow.connect.kafka.KafkaProperties;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.kafka.KafkaSession;
import com.noleme.flow.connect.kafka.module.KafkaModule;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition.Connection;
import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.FakeS3;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.apache.kafka.clients.producer.Callback;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.ByteArraySerializer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stands for the services of {@code compose.yaml}, with the same data: two stores, a database, a folder and some topics.
 */
public final class SampleWorld implements AutoCloseable
{
    private final FakeS3 store = new FakeS3();
    private final FakeS3 backup = new FakeS3();
    private final String database = "shop_" + NUMBER.incrementAndGet();
    private final Path folder;
    private final Broker broker = new Broker();
    private final Map<String, Broker> topics = new ConcurrentHashMap<>();
    private final List<MockProducer<byte[], byte[]>> producers = new CopyOnWriteArrayList<>();

    /* From the module app, where the tests run */
    private static final Path SERVICES = Path.of("../services");
    private static final Path SHOP = Path.of("src/main/resources/demo");
    private static final Path DATA = Path.of("../data");
    private static final int PARTITIONS = 2;
    private static final Duration SILENCE = Duration.ofMillis(200);
    private static final AtomicInteger NUMBER = new AtomicInteger();

    /** One server for all the worlds, each with a database of its own. It stops with the tests. */
    private static final class Server
    {
        private static final EmbeddedPostgres POSTGRES = start();

        private static EmbeddedPostgres start()
        {
            try {
                return EmbeddedPostgres.start();
            }
            catch (IOException e) {
                throw new ExceptionInInitializerError(e);
            }
        }
    }

    public SampleWorld() throws Exception
    {
        this.fillStore();
        this.fillDatabase();
        this.folder = Files.createTempDirectory("playground-folder-");
        /* Not what the flows of someone wrote there */
        copy(DATA.resolve("sales"), this.folder.resolve("sales"));
        this.fillTopic("visits");
    }

    public Map<String, Connection> connections()
    {
        return Map.of(
            "store", s3(this.store),
            "backup", s3(this.backup),
            "shop", new Connection("jdbc", Formats.JSON.createObjectNode().put("url", Server.POSTGRES.getJdbcUrl("postgres", this.database) + "&stringtype=unspecified")),
            "folder", new Connection("files", Formats.JSON.createObjectNode().put("path", this.folder.toString())),
            "events", new Connection("kafka", Formats.JSON.createObjectNode().put("servers", "in memory")),
            /* Nothing answers there: no test reads the real one */
            "wikidata", new Connection("wikidata", Formats.JSON.createObjectNode().put("queries", "http://127.0.0.1:9/sparql").put("search", "http://127.0.0.1:9/search"))
        );
    }

    /** The stores take any key. */
    public SecretResolver secrets()
    {
        return key -> key.equals("LOCAL_PASSWORD") ? Optional.of("any") : Optional.empty();
    }

    /** The same modules, that of Kafka with the broker that is in memory. */
    public List<FlowModule<?>> in(List<FlowModule<?>> modules)
    {
        return modules.stream()
            .<FlowModule<?>>map(module -> module instanceof KafkaModule ? new KafkaModule((_, _) -> new KafkaSession(_ -> () -> new KafkaReader(this.broker.consumer(), KafkaProperties.of(SILENCE)), this::producer)) : module)
            .toList()
        ;
    }

    /** What it sends can be read. A topic is made as something is first sent to it. */
    private Producer<byte[], byte[]> producer()
    {
        var producer = new MockProducer<>(true, null, new ByteArraySerializer(), new ByteArraySerializer()) {
            @Override
            public synchronized Future<RecordMetadata> send(ProducerRecord<byte[], byte[]> record, Callback callback)
            {
                SampleWorld.this.topics.computeIfAbsent(record.topic(), topic -> SampleWorld.this.broker.topic(topic, PARTITIONS));
                var text = new String(record.value(), StandardCharsets.UTF_8);
                if (record.key() == null)
                    SampleWorld.this.broker.send(record.topic(), 0, Instant.now(), text);
                else
                    SampleWorld.this.broker.sendWithKey(record.topic(), Math.floorMod(Arrays.hashCode(record.key()), PARTITIONS), Instant.now(), new String(record.key(), StandardCharsets.UTF_8), text);
                return super.send(record, callback);
            }
        };
        this.producers.add(producer);
        return producer;
    }

    /** Whether each client that sent something to a topic is still open, the first one first. */
    public List<Boolean> areOpen(String topic)
    {
        return this.producers.stream().filter(one -> one.history().stream().anyMatch(record -> record.topic().equals(topic))).map(one -> !one.closed()).toList();
    }

    @Override
    public void close() throws Exception
    {
        this.store.close();
        this.backup.close();
        try (var all = Files.walk(this.folder)) {
            for (var file : all.sorted(Comparator.reverseOrder()).toList())
                Files.deleteIfExists(file);
        }
    }

    private static Connection s3(FakeS3 store)
    {
        var config = Formats.JSON.createObjectNode().put("endpoint", store.endpoint().toString());
        config.putObject("accessKey").put("secret", "LOCAL_PASSWORD");
        config.putObject("secretKey").put("secret", "LOCAL_PASSWORD");
        return new Connection("s3", config);
    }

    /** A folder for each bucket. */
    private void fillStore() throws IOException
    {
        var from = SHOP.resolve("store");
        try (var files = Files.walk(from)) {
            for (var file : files.filter(Files::isRegularFile).map(from::relativize).filter(file -> file.getNameCount() > 1).toList())
                this.store.bucket(file.getName(0).toString()).put(file.subpath(1, file.getNameCount()).toString(), Files.readAllBytes(from.resolve(file)));
        }
    }

    private void fillDatabase() throws SQLException, IOException
    {
        try (var connection = Server.POSTGRES.getPostgresDatabase().getConnection(); var statement = connection.createStatement()) {
            statement.execute("create database " + this.database);
        }
        try (var connection = Server.POSTGRES.getDatabase("postgres", this.database).getConnection(); var statement = connection.createStatement()) {
            statement.execute(Files.readString(SHOP.resolve("shop.sql")));
        }
    }

    private void fillTopic(String topic) throws IOException
    {
        this.topics.put(topic, this.broker.topic(topic, 1));
        /* A broker gives a record the time when it is sent */
        for (var line : Files.readAllLines(SERVICES.resolve("topics/" + topic + ".jsonl")))
            this.broker.send(topic, 0, Instant.now(), line);
    }

    private static void copy(Path from, Path to) throws IOException
    {
        try (var files = Files.walk(from)) {
            for (var file : files.toList())
                Files.copy(file, to.resolve(from.relativize(file).toString()));
        }
    }
}
