package com.noleme.flow.connect.s3.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.s3.S3Location;

/**
 * A fixed location: an object, or a prefix.
 */
public record S3ObjectAt(
    String bucket,
    @JsonPropertyDescription("The key of an object, or a prefix that ends with `/`") String key
) implements Extractor<S3Location>
{
    @Override
    public S3Location extract()
    {
        return new S3Location(this.bucket, this.key);
    }
}
