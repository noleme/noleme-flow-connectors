package com.noleme.flow.connect.s3;

import java.time.Instant;

/**
 * An object, as a listing tells it.
 */
public record S3Entry(S3Location location, long size, Instant lastModified) {}
