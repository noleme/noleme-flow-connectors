package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.FilesFolder;

import java.io.InputStream;
import java.nio.file.Files;

/**
 * Opens the file of a folder that has the given name.
 */
public record FilesReadFile<I>(FilesFolder folder) implements Transformer<I, InputStream>
{
    @Override
    public InputStream transform(I name) throws Exception
    {
        return Files.newInputStream(this.folder.at(name));
    }
}
