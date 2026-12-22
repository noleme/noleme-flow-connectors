package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.Watermarks;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.archive.FlowArchive;
import com.noleme.flow.connect.archive.slice.OpenArchive;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.commons.FlowHttp;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.commons.slice.OpenFiles;
import com.noleme.flow.connect.commons.slice.SaveFiles;
import com.noleme.flow.connect.commons.slice.SkipDone;
import com.noleme.flow.connect.commons.slice.WriteLines;
import com.noleme.flow.connect.commons.slice.WriteWindows;
import com.noleme.flow.connect.jdbc.FlowJdbc;
import com.noleme.flow.connect.jdbc.slice.QueryEach;
import com.noleme.flow.connect.kafka.FlowKafka;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.kafka.slice.ReadTopic;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Entry;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.connect.s3.slice.MoveObjects;
import com.noleme.flow.connect.s3.slice.OpenObjects;
import com.noleme.flow.connect.s3.slice.SaveObjects;
import com.noleme.flow.connect.s3.slice.WriteLinesToObject;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import com.noleme.flow.connect.tablesaw.slice.OneTable;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import software.amazon.awssdk.services.s3.S3Client;
import tech.tablesaw.api.Table;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import javax.sql.DataSource;

import static tech.tablesaw.api.ColumnType.LONG;

final class SliceSamples
{
    private SliceSamples() {}

    /**
     * Backs up a directory into a bucket.
     */
    static Recipient<Collection<S3Location>> upload(Path directory, S3Client s3)
    {
        return Flow.from(() -> directory)
            .pipe(new OpenFiles("**", 4))
            .pipe(new SaveObjects(s3, S3Location.of("s3://backup")))
            .accumulate()
            .collect()
        ;
    }

    /**
     * Downloads a bucket into a directory.
     */
    static Recipient<Collection<Path>> download(S3Client s3, Path directory)
    {
        return Flow.from(() -> S3Location.of("s3://backup"))
            .pipe(new OpenObjects(s3, 4))
            .pipe(new SaveFiles(directory))
            .accumulate()
            .collect()
        ;
    }

    /**
     * Unpacks a {@code .tar.gz} into a bucket.
     */
    static Node unpack(Path archive, S3Client s3)
    {
        return Flow.from(() -> archive)
            .open(Files::newInputStream)
            .open(FlowGzip.decompress())
            .pipe(new OpenArchive(FlowArchive.untar(100 * 1024 * 1024), 4))
            .pipe(new SaveObjects(s3, S3Location.of("s3://unpacked")))
        ;
    }

    /**
     * Downloads a list of files, and skips the missing ones.
     */
    static Recipient<Collection<Path>> downloads(HttpClient client, List<URI> uris, Path directory)
    {
        var each = Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(4);

        /* Any two nodes make a Contents: here, what is missing is skipped */
        return new Contents(
            each.pipe(uri -> uri.getPath().substring(1)),
            each.open(FlowHttp.get(client)).nonFatal(letter -> System.err.println("skipped: " + letter.cause().getMessage()))
        )
            .pipe(new SaveFiles(directory))
            .accumulate()
            .collect()
        ;
    }

    /**
     * Filters a large file into another one, gzipped.
     */
    static Recipient<Path> filterLargeFile(Path orders, Path large)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowJson.values(Order.class)).setMaxParallelism(8)
            .interruptIf(order -> order.amount() < 1_000)
            .pipe(FlowJson.write())
            .pipe(new WriteLines(Flow.from(() -> large), GZIPOutputStream::new))
            .collect()
        ;
    }

    /**
     * Exports a table to one large object.
     */
    static Recipient<S3Location> tableToObject(DataSource database, Path scratch, S3Client s3)
    {
        return Flow.open(database::getConnection)
            .open(FlowJdbc.query("select * from orders"))
            .stream(FlowJdbc.rows(JdbcSamples::order)).setMaxParallelism(4)
            .pipe(FlowJson.write())
            .pipe(new WriteLinesToObject(s3, scratch, Flow.from(() -> S3Location.of("s3://exports/orders.jsonl.gz")), GZIPOutputStream::new))
            .collect()
        ;
    }

    /**
     * A file per customer, each from its own query.
     */
    static Recipient<Collection<Path>> filePerCustomer(DataSource database, List<String> customers, Path directory)
    {
        var each = Flow.stream(() -> new IterableGenerator<>(customers)).setMaxParallelism(2); // two connections at once

        return each
            .pipe(new QueryEach<>(database, "select * from orders where customer = ?", (query, customer) -> query.setString(1, customer), JdbcSamples::order))
            .pipe(FlowJson.write())
            .pipe(new WriteLines(each.pipe(customer -> directory.resolve(customer + ".jsonl")))) // a stream in a stream: a file per customer
            .accumulate()
            .collect()
        ;
    }

    /**
     * Handles only the objects that a previous run didn't.
     */
    static Recipient<Collection<S3Location>> onlyNewOnes(S3Client s3)
    {
        var todo = Flow.from(() -> S3Location.of("s3://orders/2026/"))
            .stream(FlowS3.list(s3)).setMaxParallelism(8)
            .pipe(S3Entry::location)
            .pipe(new SkipDone<>(from -> new S3Location("totals", from.key().replace(".json.gz", ".json")), FlowS3.exists(s3)))
        ;
        return todo.source()
            .open(FlowS3.read(s3))
            .open(FlowGzip.decompress())
            .pipe(FlowJson.parse(Order[].class))
            .pipe(all -> CommonsSamples.totals(List.of(all)))
            .pipe(FlowJson.write())
            .join(todo.target(), FlowS3.write(s3))
            .accumulate()
            .collect()
        ;
    }

    /**
     * Handles incoming objects, then moves each one to an archive.
     */
    static Node archiveOnceDone(S3Client s3, Path directory)
    {
        var incoming = Flow.from(() -> S3Location.of("s3://incoming/"))
            .stream(FlowS3.list(s3)).setMaxParallelism(4)
            .pipe(S3Entry::location)
        ;
        var saved = new Contents(incoming.pipe(S3Location::key), incoming.open(FlowS3.read(s3)))
            .pipe(new SaveFiles(directory))
        ;
        return incoming
            .waitFor(saved)
            .pipe(new MoveObjects(s3, from -> new S3Location("archive", from.key())))
        ;
    }

    /**
     * An endless topic into an object per hour.
     */
    static Node topicToBucket(Extractor<KafkaReader> kafka, S3Client s3)
    {
        var lateness = Watermarks.bounded(Duration.ofMinutes(1)).idleAfter(Duration.ofMinutes(5));

        return Flow.open(kafka)
            .pipe(new ReadTopic<>(FlowKafka.read("orders"), FlowJson.parseBytes(Order.class), lateness, 16))
            .pipe(new WriteWindows<>(
                Duration.ofHours(1),
                orders -> FlowGzip.compress().transform(FlowJson.write().transform(orders)),
                hour -> new S3Location("orders", hour + ".json.gz"),
                FlowS3.writeIfAbsent(s3)
            ))
        ;
    }

    /**
     * The CSVs of a bucket as one table.
     */
    static Recipient<Table> oneTable(S3Client s3)
    {
        return Flow.from(() -> S3Location.of("s3://sales/2026/"))
            .pipe(new OpenObjects(s3, 4))
            .pipe(new OneTable(FlowTablesaw.readCsv(Map.of("amount", LONG)), "shop"))
            .collect()
        ;
    }
}
