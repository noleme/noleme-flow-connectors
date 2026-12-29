package com.noleme.flow.connect.archive.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.archive.ArchivedFile;
import com.noleme.flow.connect.commons.slice.Contents;
import com.noleme.flow.slice.Slice;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

/**
 * Streams the files of an archive, with their names. Those come from the archive, so they aren't to be trusted.
 */
public final class ArchiveOpenFiles extends Slice<FlowOut<InputStream>, Contents>
{
    private final Transformer<InputStream, Generator<ArchivedFile>> files;
    private final int maxParallelism;

    /**
     * @param files e.g. {@code FlowArchive.untar(maxSize)}
     * @param maxParallelism how many files are held in memory at once
     */
    public ArchiveOpenFiles(Transformer<InputStream, Generator<ArchivedFile>> files, int maxParallelism)
    {
        super("open archive");
        this.files = files;
        this.maxParallelism = maxParallelism;
    }

    @Override
    protected Contents define(FlowOut<InputStream> archive)
    {
        var files = archive.stream(this.files).setMaxParallelism(this.maxParallelism);

        return new Contents(files.pipe(ArchivedFile::name), files.pipe(file -> new ByteArrayInputStream(file.content())));
    }
}
