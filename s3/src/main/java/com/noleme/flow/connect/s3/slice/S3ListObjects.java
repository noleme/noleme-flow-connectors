package com.noleme.flow.connect.s3.slice;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Entry;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Streams the locations of the objects under a prefix.
 */
public final class S3ListObjects extends Slice<FlowOut<S3Location>, FlowOut<S3Location>>
{
    private final S3Client client;
    private final int atOnce;

    public S3ListObjects(
        S3Client client,
        @JsonPropertyDescription("Maximum number of files processed at the same time") @JsonProperty(defaultValue = "1") @Limits(min = 1, max = 64) int atOnce
    )
    {
        super("list objects");
        this.client = client;
        this.atOnce = atOnce;
    }

    @Override
    protected FlowOut<S3Location> define(FlowOut<S3Location> prefix)
    {
        return prefix
            .stream(FlowS3.list(this.client)).setMaxParallelism(this.atOnce).name("each object")
            .pipe(S3Entry::location)
        ;
    }
}
