package com.noleme.flow.connect.commons.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.FilesFolder;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.slice.Slice;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Saves each content as a file of a directory, under its name, and gives its path. A file is complete or absent, and a name
 * that leads out of the directory fails. Of two contents with the same name, the last one stays: so it is for {@code a} and
 * {@code A}, where the system takes them for the same file.
 */
public final class FilesSaveAll extends Slice<Contents, FlowOut<Path>>
{
    private final Supplier<Path> directory;

    public FilesSaveAll(Path directory)
    {
        this(() -> directory);
    }

    @JsonCreator
    public FilesSaveAll(FilesFolder folder, @JsonPropertyDescription("The subfolder to write to") Optional<String> into)
    {
        this(() -> into.map(folder::at).orElseGet(folder::path));
    }

    private FilesSaveAll(Supplier<Path> directory)
    {
        super("save files");
        this.directory = directory;
    }

    @Override
    protected FlowOut<Path> define(Contents contents)
    {
        return contents.content().join(contents.name().pipe(FlowFile.within(this.directory.get())), FlowFile.writeStream());
    }
}
