package com.noleme.flow.connect.s3.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.s3.S3Location;

/**
 * Builds a location from a value, such as a day or a name.
 */
public record S3ObjectNamed<I>(
    String bucket,
    @JsonPropertyDescription("The path, where `{}` is replaced with the value, as in `orders/{}/`") String path
) implements Transformer<I, S3Location> {
    @Override
    public S3Location transform(I value)
    {
        return new S3Location(this.bucket, this.path.replace("{}", value.toString()));
    }
}
