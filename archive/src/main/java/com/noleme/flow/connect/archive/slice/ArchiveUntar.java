package com.noleme.flow.connect.archive.slice;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.archive.FlowArchive;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.slice.Slice;

import java.io.InputStream;

/**
 * {@link ArchiveOpenFiles}, for a tar.
 */
public final class ArchiveUntar extends Slice<FlowOut<InputStream>, Contents>
{
    private final int maxSize;
    private final int atOnce;

    public ArchiveUntar(
        @JsonPropertyDescription("Maximum size of a file, in bytes. Larger files fail, because each file is held in memory") @JsonProperty(defaultValue = "50000000") @Limits(min = 1, max = 1_000_000_000) int maxSize,
        @JsonPropertyDescription("Maximum number of files held in memory at the same time") @JsonProperty(defaultValue = "1") @Limits(min = 1, max = 64) int atOnce
    )
    {
        super("untar");
        this.maxSize = maxSize;
        this.atOnce = atOnce;
    }

    @Override
    protected Contents define(FlowOut<InputStream> archive)
    {
        return archive.pipe(new ArchiveOpenFiles(FlowArchive.untar(this.maxSize), this.atOnce));
    }
}
