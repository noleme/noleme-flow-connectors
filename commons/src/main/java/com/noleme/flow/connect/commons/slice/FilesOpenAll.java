package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.slice.Slice;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Streams the files of a directory, open, with their names.
 */
public final class FilesOpenAll extends Slice<FlowOut<Path>, Contents>
{
    private final String glob;
    private final int maxParallelism;

    /**
     * @param glob which files, e.g. {@code *.csv}, or {@code **.csv} at any depth
     * @param maxParallelism how many are open at once
     */
    public FilesOpenAll(String glob, int maxParallelism)
    {
        super("open files");
        this.glob = glob;
        this.maxParallelism = maxParallelism;
    }

    @Override
    protected Contents define(FlowOut<Path> directory)
    {
        var files = directory
            .pipe(FlowFile.list(this.glob))
            .stream(IterableGenerator::new).setMaxParallelism(this.maxParallelism)
        ;
        return new Contents(
            files.join(directory, (file, root) -> root.relativize(file).toString().replace(File.separatorChar, '/')),
            files.open(Files::newInputStream)
        );
    }
}
