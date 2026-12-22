package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.archive.ArchivedFile;
import com.noleme.flow.connect.archive.FlowArchive;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.commons.FlowHttp;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

final class ArchiveSamples
{
    private static final int MAX_SIZE = 100 * 1024 * 1024;

    private ArchiveSamples() {}

    /**
     * Totals from the JSON files of a zip, downloaded and read on the fly.
     */
    static Recipient<Map<String, Long>> zipOverHttp(HttpClient client, URI archive)
    {
        return Flow.from(() -> archive)
            .open(FlowHttp.get(client))
            .stream(FlowArchive.unzip(MAX_SIZE)).setMaxParallelism(4)
            .interruptIf(file -> !file.name().endsWith(".json"))
            .pipe(ArchivedFile::content)
            .pipe(FlowJson.parseBytes(Order[].class))
            .pipe(orders -> CommonsSamples.totals(List.of(orders)))
            .accumulate(CommonsSamples::merge)
            .collect()
        ;
    }

    /**
     * Unpacks a {@code .tar.gz} into a bucket.
     */
    static Node tarToBucket(Path archive, S3Client s3)
    {
        var files = Flow.from(() -> archive)
            .open(Files::newInputStream)
            .open(FlowGzip.decompress())
            .stream(FlowArchive.untar(MAX_SIZE)).setMaxParallelism(4)
        ;
        return files
            .pipe(ArchivedFile::content)
            .join(files.pipe(file -> new S3Location("unpacked", file.name())), FlowS3.write(s3))
        ;
    }
}
