package com.noleme.flow.connect.s3.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Optional;

/**
 * Saves each content as an object under a prefix, with its name, and gives its location. Large ones go in parts.
 */
public final class S3SaveObjects extends Slice<Contents, FlowOut<S3Location>>
{
    private final S3Client client;
    private final S3Location prefix;

    /**
     * @param prefix a whole bucket, or a prefix that ends with {@code /}
     */
    public S3SaveObjects(S3Client client, S3Location prefix)
    {
        super("save objects");
        if (!prefix.key().isEmpty() && !prefix.key().endsWith("/"))
            throw new IllegalArgumentException(prefix + " doesn't end with a /, so names would be glued to it");
        this.client = client;
        this.prefix = prefix;
    }

    @JsonCreator
    public S3SaveObjects(
        S3Client client,
        String bucket,
        @JsonPropertyDescription("The prefix to save under. It ends with `/`") Optional<String> prefix
    )
    {
        this(client, new S3Location(bucket, prefix.orElse("")));
    }

    @Override
    protected FlowOut<S3Location> define(Contents contents)
    {
        return contents.content().join(
            contents.name().pipe(name -> new S3Location(this.prefix.bucket(), this.prefix.key() + name)),
            FlowS3.writeStream(this.client)
        );
    }
}
