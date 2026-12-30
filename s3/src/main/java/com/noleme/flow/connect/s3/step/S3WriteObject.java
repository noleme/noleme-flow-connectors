package com.noleme.flow.connect.s3.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Writes bytes as an object, and gives its location.
 */
public record S3WriteObject(
    S3Client client,
    @JsonPropertyDescription("Keeps an existing object instead of replacing it") @JsonProperty(defaultValue = "false") boolean ifAbsent
) implements BiTransformer<byte[], S3Location, S3Location> {
    @Override
    public S3Location transform(byte[] bytes, S3Location to) throws Exception
    {
        return (this.ifAbsent ? FlowS3.writeIfAbsent(this.client) : FlowS3.write(this.client)).transform(bytes, to);
    }
}
