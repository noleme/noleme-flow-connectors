package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.commons.FlowHttp;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.connect.commons.generator.BatchGenerator;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Entry;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.Slice;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import software.amazon.awssdk.services.s3.S3Client;
import tech.tablesaw.api.LongColumn;
import tech.tablesaw.api.StringColumn;
import tech.tablesaw.api.Table;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static tech.tablesaw.aggregate.AggregateFunctions.max;
import static tech.tablesaw.aggregate.AggregateFunctions.sum;
import static tech.tablesaw.api.ColumnType.LONG;

final class CombinedSamples
{
    private CombinedSamples() {}

    record Hour(Instant start, Collection<Order> orders) {}

    /**
     * An endless topic into an object per hour. Records are committed once their object is written.
     */
    static Node topicToBucket(Extractor<KafkaReader> kafka, S3Client s3)
    {
        var hours = Flow.open(kafka).stream(FlowKafka.read("orders")).setMaxParallelism(16)
            .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofMinutes(1)).idleAfter(Duration.ofMinutes(5)))
            .pipe(ConsumerRecord::value)
            .pipe(FlowJson.parseBytes(Order.class))
            .accumulate(Window.tumbling(Duration.ofHours(1)), Hour::new)
        ;
        /* The records of an hour are committed once its object is written */
        return hours
            .pipe(Hour::orders)
            .pipe(FlowJson.write())
            .pipe(FlowGzip.compress())
            .join(hours.pipe(hour -> new S3Location("orders", hour.start() + ".json.gz")), FlowS3.writeIfAbsent(s3))
        ;
    }

    /**
     * A CSV report for each hour that is over.
     */
    static Node hourlyTables(Extractor<KafkaReader> kafka, S3Client s3)
    {
        record Report(Instant hour, Table orders) {}

        /* Started every ten minutes: the hours that are over are written, the current one is left to a next run */
        var hours = Flow.open(kafka).stream(FlowKafka.readAvailable("orders")).setMaxParallelism(16)
            .timed(FlowKafka.time(), Watermarks.bounded(Duration.ofMinutes(1)))
            .pipe(ConsumerRecord::value)
            .pipe(FlowJson.parseBytes(Order.class))
            .accumulate(Window.tumbling(Duration.ofHours(1)), (hour, orders) -> new Report(hour, Table.create(
                StringColumn.create("customer", orders.stream().map(Order::customer)),
                LongColumn.create("amount", orders.stream().mapToLong(Order::amount))
            )))
        ;
        return hours
            .pipe(Report::orders)
            .pipe(orders -> orders.summarize("amount", sum, max).by("customer"))
            .pipe(sums -> Table.create(
                sums.column("customer"),
                sums.doubleColumn("Sum [amount]").asLongColumn().setName("total"),
                sums.doubleColumn("Max [amount]").asLongColumn().setName("largest")
            ))
            .pipe(FlowTablesaw.writeCsv())
            .join(hours.pipe(report -> new S3Location("reports", report.hour() + ".csv")), FlowS3.writeIfAbsent(s3))
        ;
    }

    private static final String SAVE = "insert into orders (id, customer, amount, at) values (?, ?, ?, ?) on conflict (id) do nothing";

    /**
     * Loads every object of a prefix into a database.
     */
    static Node bucketToDatabase(S3Client s3, DataSource database)
    {
        var json = FlowJson.values(Order.class);

        return Flow.from(() -> S3Location.of("s3://orders/2026/12/"))
            .stream(FlowS3.list(s3)).setMaxParallelism(4)
            .pipe(S3Entry::location)
            .open(FlowS3.read(s3))
            .open(FlowGzip.decompress())
            .stream(in -> BatchGenerator.of(json.transform(in), 500))
            .sink(FlowJdbc.writeAll(database, SAVE, (statement, order) -> {
                statement.setString(1, order.id());
                statement.setString(2, order.customer());
                statement.setLong(3, order.amount());
                statement.setString(4, order.at().toString());
            }))
        ;
    }

    /**
     * Keeps an API's response as it is, then makes a report from it.
     */
    static Recipient<S3Location> keepTheResponse(HttpClient client, URI csv, S3Client s3)
    {
        var raw = Flow.from(() -> csv)
            .open(FlowHttp.get(client))
            .join(Flow.from(() -> S3Location.of("s3://raw/orders.csv")), FlowS3.writeStream(s3))
        ;
        return raw // a later run can start from here, without asking the API again
            .open(FlowS3.read(s3))
            .pipe(FlowTablesaw.readCsv(Map.of("amount", LONG)))
            .pipe(table -> table.summarize("amount", sum).by("customer"))
            .pipe(sums -> Table.create(sums.column("customer"), sums.doubleColumn("Sum [amount]").asLongColumn().setName("total")))
            .pipe(FlowTablesaw.writeCsv())
            .join(Flow.from(() -> S3Location.of("s3://reports/orders.csv")), FlowS3.write(s3))
            .collect()
        ;
    }

    /**
     * Exports a table to one large object.
     */
    static Recipient<S3Location> databaseToBucket(DataSource database, Path scratch, S3Client s3)
    {
        var file = Flow.open(() -> new PendingFile(scratch.resolve("orders.jsonl.gz"), GZIPOutputStream::new));

        var written = Flow.open(database::getConnection)
            .open(FlowJdbc.query("select * from orders"))
            .stream(FlowJdbc.rows(JdbcSamples::order)).setMaxParallelism(4)
            .pipe(FlowJson.write())
            .join(file, (order, out) -> out.appendLine(order))
            .accumulate(Collection::size)
        ;
        return file.waitFor(written)
            .open(PendingFile::read)
            .join(Flow.from(() -> S3Location.of("s3://exports/orders.jsonl.gz")), FlowS3.writeStream(s3))
            .collect()
        ;
    }

    /**
     * What it does with orders, and nothing of where they come from: a test feeds it bytes.
     */
    static final Slice<FlowOut<InputStream>, Recipient<Integer>> LARGE_ORDERS = Slice.of("large orders", in -> in
        .stream(FlowJson.values(Order.class)).setMaxParallelism(8)
        .interruptIf(order -> order.amount() < 1_000)
        .accumulate(Collection::size)
        .collect()
    );

    /**
     * The same steps on a file, an object, a URL and bytes.
     */
    static List<Recipient<Integer>> sameSteps(Path file, S3Client s3, HttpClient client, URI api, byte[] content)
    {
        return List.of(
            Flow.from(() -> file).open(Files::newInputStream).sink(LARGE_ORDERS),
            Flow.from(() -> S3Location.of("s3://orders/today.json")).open(FlowS3.read(s3)).sink(LARGE_ORDERS),
            Flow.from(() -> api).open(FlowHttp.get(client)).sink(LARGE_ORDERS),
            Flow.<InputStream>from(() -> new ByteArrayInputStream(content)).sink(LARGE_ORDERS)
        );
    }
}
