package com.noleme.flow.connect.commons.step;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.commons.FilesFolder;
import com.noleme.flow.connect.commons.FlowFile;

import java.nio.file.Path;

/**
 * Writes bytes to a file of a folder, and gives its path. The file only appears once it is complete.
 */
public record FilesWriteFile<N>(FilesFolder folder) implements BiTransformer<byte[], N, Path>
{
    @Override
    public Path transform(byte[] bytes, N name) throws Exception
    {
        return FlowFile.write().transform(bytes, this.folder.at(name));
    }
}
