package com.noleme.flow.connect.s3.step;

import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Deletes an object.
 */
public record S3DeleteObject(S3Client client) implements Loader<S3Location>
{
    @Override
    public void load(S3Location object) throws Exception
    {
        FlowS3.delete(this.client).load(object);
    }
}
