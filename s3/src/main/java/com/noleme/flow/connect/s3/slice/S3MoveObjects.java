package com.noleme.flow.connect.s3.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Moves objects within a store, and gives where they are. S3 can't rename: each one is copied, and deleted once it is. Of
 * two that have the same target, only the last one is left.
 */
public final class S3MoveObjects extends Slice<FlowOut<S3Location>, FlowOut<S3Location>>
{
    private final S3Client client;
    private final Transformer<S3Location, S3Location> target;

    public S3MoveObjects(S3Client client, Transformer<S3Location, S3Location> target)
    {
        super("move objects");
        this.client = client;
        this.target = target;
    }

    /**
     * Moves them to another bucket, or under another prefix.
     */
    @JsonCreator
    public S3MoveObjects(
        S3Client client,
        String bucket,
        @JsonPropertyDescription("Text added before the key of each object") String prefix
    )
    {
        this(client, from -> new S3Location(bucket, prefix + from.key()));
    }

    @Override
    protected FlowOut<S3Location> define(FlowOut<S3Location> objects)
    {
        var copied = objects.join(objects.pipe(this::target), FlowS3.copy(this.client));
        var deleted = objects.waitFor(copied).sink(FlowS3.delete(this.client));

        return copied.waitFor(deleted);
    }

    /* An object that is copied to itself would then be deleted */
    private S3Location target(S3Location from) throws Exception
    {
        var to = this.target.transform(from);
        if (to.equals(from))
            throw new IllegalArgumentException("cannot move " + from + " to itself");
        return to;
    }
}
