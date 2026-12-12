package com.noleme.flow.connect.s3;

import java.util.Objects;

/**
 * Where an object is, or what the keys of several start with.
 *
 * @param key without a leading slash; empty for a whole bucket
 */
public record S3Location(String bucket, String key)
{
    private static final String SCHEME = "s3://";

    public S3Location
    {
        Objects.requireNonNull(bucket, "bucket cannot be null");
        Objects.requireNonNull(key, "key cannot be null");
        if (bucket.isEmpty())
            throw new IllegalArgumentException("bucket cannot be empty");
    }

    /**
     * @param uri e.g. {@code s3://orders/2026/12/23.json.gz}, not encoded
     */
    public static S3Location of(String uri)
    {
        if (!uri.startsWith(SCHEME))
            throw new IllegalArgumentException("expected an s3:// location, got " + uri);
        var parts = uri.substring(SCHEME.length()).split("/", 2);
        return new S3Location(parts[0], parts.length > 1 ? parts[1] : "");
    }

    @Override
    public String toString()
    {
        return SCHEME + this.bucket + "/" + this.key;
    }
}
