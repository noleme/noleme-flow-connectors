package com.noleme.flow.connect.s3.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Entry;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Streams the objects of a prefix, open, with their names after its last {@code /}. The "directories" that some tools
 * create are left out.
 */
public final class OpenObjects extends Slice<FlowOut<S3Location>, Contents>
{
    private final S3Client client;
    private final int maxParallelism;

    /**
     * @param maxParallelism how many are open at once
     */
    public OpenObjects(S3Client client, int maxParallelism)
    {
        super("open objects");
        this.client = client;
        this.maxParallelism = maxParallelism;
    }

    @Override
    protected Contents define(FlowOut<S3Location> prefix)
    {
        var objects = prefix
            .stream(FlowS3.list(this.client)).setMaxParallelism(this.maxParallelism)
            .pipe(S3Entry::location)
            .interruptIf(object -> object.key().endsWith("/"))
        ;
        return new Contents(
            objects.join(prefix, (object, from) -> object.key().substring(from.key().lastIndexOf('/') + 1)),
            objects.open(FlowS3.read(this.client))
        );
    }
}
