package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Entry;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

final class S3Samples
{
    private S3Samples() {}

    /**
     * Totals from one gzipped object.
     */
    static Recipient<Map<String, Long>> oneObject(S3Client s3)
    {
        return Flow.from(() -> S3Location.of("s3://orders/2026/12/23.json.gz"))
            .open(FlowS3.read(s3))
            .open(FlowGzip.decompress())
            .pipe(FlowJson.parse(Order[].class))
            .pipe(all -> CommonsSamples.totals(List.of(all)))
            .collect()
        ;
    }

    /**
     * A client for a store that isn't Amazon's.
     */
    static S3Client client(URI endpoint, AwsCredentialsProvider credentials)
    {
        /* For Amazon's own: S3Client.create() */
        return FlowS3.compatible(endpoint)
            .region(Region.of("auto"))
            .credentialsProvider(credentials)
            .build()
        ;
    }

    /**
     * Every object under a prefix, eight at a time, into one report.
     */
    static Recipient<S3Location> wholePrefix(S3Client s3)
    {
        return Flow.from(() -> S3Location.of("s3://orders/2026/12/"))
            .stream(FlowS3.list(s3)).setMaxParallelism(8) // however many there are
            .pipe(S3Entry::location)
            .open(FlowS3.read(s3)) // each one is closed once its item is done
            .open(FlowGzip.decompress())
            .pipe(FlowJson.parse(Order[].class))
            .pipe(all -> CommonsSamples.totals(List.of(all)))
            .accumulate(CommonsSamples::merge)
            .pipe(FlowJson.write())
            .join(Flow.from(() -> S3Location.of("s3://reports/2026-12.json")), FlowS3.write(s3))
            .collect()
        ;
    }

    /**
     * Backs up a directory. Large files go in parts.
     */
    static Recipient<Collection<S3Location>> upload(S3Client s3, Path directory)
    {
        var files = Flow.from(() -> directory)
            .pipe(FlowFile.list("**"))
            .stream(IterableGenerator::new).setMaxParallelism(4)
        ;
        var targets = files.pipe(file -> new S3Location("backup", directory.relativize(file).toString()));

        return files
            .open(Files::newInputStream)
            .join(targets, FlowS3.writeStream(s3)) // large files are sent in parts
            .accumulate()
            .collect()
        ;
    }

    /**
     * Downloads a bucket into a directory.
     */
    static Recipient<Collection<Path>> download(S3Client s3, Path directory)
    {
        var objects = Flow.from(() -> S3Location.of("s3://backup"))
            .stream(FlowS3.list(s3)).setMaxParallelism(4)
            .interruptIf(object -> object.location().key().endsWith("/")) // the "directories" that some tools create
            .pipe(S3Entry::location)
        ;
        var targets = objects.pipe(S3Location::key).pipe(FlowFile.within(directory)); // a key such as ../x is refused

        return objects
            .open(FlowS3.read(s3))
            .join(targets, FlowFile.writeStream())
            .accumulate()
            .collect()
        ;
    }

    /**
     * Handles only the objects that a previous run didn't, so it can be started again at any time.
     */
    static Recipient<Collection<S3Location>> onlyNewOnes(S3Client s3)
    {
        var raw = Flow.from(() -> S3Location.of("s3://orders/2026/"))
            .stream(FlowS3.list(s3)).setMaxParallelism(8)
            .pipe(S3Entry::location)
        ;
        var todo = raw
            .pipe(from -> new S3Location("totals", from.key().replace(".json.gz", ".json")))
            .interruptIf(FlowS3.exists(s3)) // a previous run did this one
        ;

        return raw
            .waitFor(todo) // so an object that was done isn't even opened
            .open(FlowS3.read(s3))
            .open(FlowGzip.decompress())
            .pipe(FlowJson.parse(Order[].class))
            .pipe(all -> CommonsSamples.totals(List.of(all)))
            .pipe(FlowJson.write())
            .join(todo, FlowS3.write(s3))
            .accumulate()
            .collect()
        ;
    }

    /**
     * Handles incoming objects, then moves each one to an archive.
     */
    static Node moveOnceDone(S3Client s3, Path directory)
    {
        var incoming = Flow.from(() -> S3Location.of("s3://incoming/"))
            .stream(FlowS3.list(s3)).setMaxParallelism(4)
            .pipe(S3Entry::location)
        ;
        var saved = incoming
            .open(FlowS3.read(s3))
            .join(incoming.pipe(S3Location::key).pipe(FlowFile.within(directory)), FlowFile.writeStream())
        ;
        /* S3 can't rename: it takes a copy, then a deletion */
        var archived = incoming
            .waitFor(saved)
            .join(incoming.pipe(at -> new S3Location("archive", at.key())), FlowS3.copy(s3))
        ;
        return incoming.waitFor(archived).sink(FlowS3.delete(s3));
    }

    /**
     * Copies a prefix from one store to another, without a file in between.
     */
    static Recipient<Collection<S3Location>> betweenStores(S3Client from, S3Client to)
    {
        var objects = Flow.from(() -> S3Location.of("s3://orders/2026/"))
            .stream(FlowS3.list(from)).setMaxParallelism(4)
            .pipe(S3Entry::location)
        ;
        return objects
            .open(FlowS3.read(from))
            .join(objects, FlowS3.writeStream(to))
            .accumulate()
            .collect()
        ;
    }

    /**
     * A large object into another large one, through a temporary file.
     */
    static Recipient<S3Location> largeResult(S3Client s3, Path scratch)
    {
        var file = Flow.open(() -> new PendingFile(scratch.resolve("large.csv.gz"), GZIPOutputStream::new));

        var written = Flow.from(() -> S3Location.of("s3://orders/2026/all.json.gz"))
            .open(FlowS3.read(s3))
            .open(FlowGzip.decompress())
            .stream(FlowJson.values(Order.class)).setMaxParallelism(8)
            .pipe(order -> (order.id() + "," + order.amount()).getBytes())
            .join(file, (line, out) -> out.appendLine(line))
            .accumulate(Collection::size)
        ;

        /* The orders and the result are never held in memory, only a number per order */
        return file.waitFor(written)
            .open(PendingFile::read) // it is never committed, so nothing stays on the disk
            .join(Flow.from(() -> S3Location.of("s3://reports/large.csv.gz")), FlowS3.writeStream(s3))
            .collect()
        ;
    }

    record Hour(Instant start, Collection<Order> orders) {}

    /**
     * An object per hour, written once and never replaced.
     */
    static Node hourlyObjects(S3Client s3, FlowOut<Order> orders)
    {
        var hours = orders
            .timed(Order::at, Watermarks.bounded(Duration.ofMinutes(5)))
            .accumulate(Window.tumbling(Duration.ofHours(1)), Hour::new)
        ;
        /* The first result of an hour is the complete one: a run that starts again mustn't replace it */
        return hours
            .pipe(Hour::orders)
            .pipe(FlowJson.write())
            .pipe(FlowGzip.compress())
            .join(hours.pipe(hour -> new S3Location("hours", hour.start() + ".json.gz")), FlowS3.writeIfAbsent(s3))
        ;
    }

    /**
     * Deletes what is older than a date.
     */
    static Node cleanUp(S3Client s3, Instant before)
    {
        return Flow.from(() -> S3Location.of("s3://scratch/"))
            .stream(FlowS3.list(s3)).setMaxParallelism(16)
            .interruptIf(object -> !object.lastModified().isBefore(before))
            .pipe(S3Entry::location)
            .sink(FlowS3.delete(s3))
        ;
    }

    /**
     * Writes an object with a content type and a cache duration.
     */
    static Node ownRequest(S3Client s3, Map<String, Long> totals)
    {
        /* For what the steps don't cover, a lambda and the client do */
        return Flow.from(() -> totals)
            .pipe(FlowJson.write())
            .sink(json -> s3.putObject(
                put -> put.bucket("public").key("totals.json").contentType("application/json").cacheControl("max-age=300"),
                RequestBody.fromBytes(json)
            ))
        ;
    }

    /**
     * Streams the orders of any prefix. How many objects are read at once is for the flow to say, so it's a parameter.
     */
    static Slice<FlowOut<S3Location>, FlowOut<Order>> orders(S3Client s3, int maxParallelism)
    {
        return Slice.of("orders", prefix -> prefix
            .stream(FlowS3.list(s3)).setMaxParallelism(maxParallelism)
            .pipe(S3Entry::location)
            .open(FlowS3.read(s3))
            .open(FlowGzip.decompress())
            .stream(FlowJson.values(Order.class))
        );
    }

    static Recipient<Integer> withSlice(S3Client s3)
    {
        return Flow.from(() -> S3Location.of("s3://orders/2026/12/"))
            .pipe(orders(s3, 8))
            .accumulate(Collection::size) // per object
            .accumulate(counts -> counts.stream().mapToInt(Integer::intValue).sum())
            .collect()
        ;
    }

    /**
     * Reads one small object.
     */
    static Recipient<Order> smallObject(S3Client s3)
    {
        return Flow.from(() -> S3Location.of("s3://orders/last.json"))
            .pipe(FlowS3.readBytes(s3)) // nothing to close, and the client starts again if the connection drops
            .pipe(FlowJson.parseBytes(Order.class))
            .collect()
        ;
    }
}
