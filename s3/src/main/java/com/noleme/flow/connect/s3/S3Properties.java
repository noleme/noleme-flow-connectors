package com.noleme.flow.connect.s3;

/**
 * How objects are read and written. {@link #DEFAULT} suits most flows.
 *
 * @param partSize how many bytes of a stream are sent at a time, and held in memory meanwhile. S3 takes 5 MiB at least, and 10,000 parts at
 *                 most: 160 GB with 16 MiB
 * @param worthReading how many bytes can be left of an object that is closed for them to be read, rather than its connection closed. Reading
 *                     that much costs less than another connection
 * @param attempts how many times to write an object that has to be absent, when other writes are under way
 */
public record S3Properties(int partSize, int worthReading, int attempts)
{
    public static final S3Properties DEFAULT = new S3Properties(16 * 1024 * 1024, 64 * 1024, 6);

    public S3Properties
    {
        if (partSize < 1 || attempts < 1)
            throw new IllegalArgumentException("partSize and attempts are 1 or more");
        if (worthReading < 0)
            throw new IllegalArgumentException("worthReading can't be negative");
    }
}
