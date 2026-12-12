package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.slice.Slice;

import java.nio.file.Path;

/**
 * Saves each content as a file of a directory, under its name, and gives its path. A file is complete or absent, and a name
 * that leads out of the directory fails. Of two contents with the same name, the last one stays: so it is for {@code a} and
 * {@code A}, where the system takes them for the same file.
 */
public final class SaveFiles extends Slice<Contents, FlowOut<Path>>
{
    private final Path directory;

    public SaveFiles(Path directory)
    {
        super("save files");
        this.directory = directory;
    }

    @Override
    protected FlowOut<Path> define(Contents contents)
    {
        return contents.content().join(contents.name().pipe(FlowFile.within(this.directory)), FlowFile.writeStream());
    }
}
