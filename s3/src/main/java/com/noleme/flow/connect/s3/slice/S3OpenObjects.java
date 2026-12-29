package com.noleme.flow.connect.s3.slice;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Entry;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Streams the objects of a prefix, open, with their names after its last {@code /}. The "directories" that some tools
 * create are left out.
 */
public final class S3OpenObjects extends Slice<FlowOut<S3Location>, Contents>
{
    private final S3Client client;
    private final int atOnce;

    /**
     * @param atOnce how many are open at once
     */
    public S3OpenObjects(
        S3Client client,
        @JsonPropertyDescription("Maximum number of files open at the same time") @JsonProperty(defaultValue = "1") @Limits(min = 1, max = 64) int atOnce
    )
    {
        super("open objects");
        this.client = client;
        this.atOnce = atOnce;
    }

    @Override
    protected Contents define(FlowOut<S3Location> prefix)
    {
        var objects = prefix
            .stream(FlowS3.list(this.client)).setMaxParallelism(this.atOnce)
            .pipe(S3Entry::location)
            .interruptIf(object -> object.key().endsWith("/"))
        ;
        return new Contents(
            objects.join(prefix, (object, from) -> object.key().substring(from.key().lastIndexOf('/') + 1)),
            objects.open(FlowS3.read(this.client))
        );
    }
}
