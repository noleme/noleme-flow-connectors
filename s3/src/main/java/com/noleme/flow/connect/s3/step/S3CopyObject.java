package com.noleme.flow.connect.s3.step;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Copies an object within the store, and gives the location of the copy.
 */
public record S3CopyObject(S3Client client) implements BiTransformer<S3Location, S3Location, S3Location>
{
    @Override
    public S3Location transform(S3Location from, S3Location to) throws Exception
    {
        return FlowS3.copy(this.client).transform(from, to);
    }
}
