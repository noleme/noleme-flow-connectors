package com.noleme.flow.connect.s3.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.InputStream;

/**
 * Opens an object.
 */
public record S3ReadObject(S3Client client) implements Transformer<S3Location, InputStream>
{
    @Override
    public InputStream transform(S3Location object) throws Exception
    {
        return FlowS3.read(this.client).transform(object);
    }
}
