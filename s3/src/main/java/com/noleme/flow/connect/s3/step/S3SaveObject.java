package com.noleme.flow.connect.s3.step;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.InputStream;

/**
 * Saves a content as an object, in parts if it is large, and gives its location.
 */
public record S3SaveObject(S3Client client) implements BiTransformer<InputStream, S3Location, S3Location>
{
    @Override
    public S3Location transform(InputStream content, S3Location to) throws Exception
    {
        return FlowS3.writeStream(this.client).transform(content, to);
    }
}
