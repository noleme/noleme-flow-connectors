package com.noleme.flow.connect.s3.slice;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.slice.CommonsSkipDone;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Keeps the objects that have no copy yet, each with where its copy goes.
 */
public final class S3MissingCopies extends Slice<FlowOut<S3Location>, S3MissingCopies.Missing>
{
    private final S3Client client;
    private final String bucket;
    private final String prefix;

    public record Missing(FlowOut<S3Location> source, FlowOut<S3Location> target) {}

    public S3MissingCopies(
        S3Client client,
        String bucket,
        @JsonPropertyDescription("Text added before the key of each object") String prefix
    )
    {
        super("missing copies");
        this.client = client;
        this.bucket = bucket;
        this.prefix = prefix;
    }

    @Override
    protected Missing define(FlowOut<S3Location> objects)
    {
        var todo = objects.pipe(new CommonsSkipDone<>(from -> new S3Location(this.bucket, this.prefix + from.key()), FlowS3.exists(this.client)));
        return new Missing(todo.source(), todo.target());
    }
}
