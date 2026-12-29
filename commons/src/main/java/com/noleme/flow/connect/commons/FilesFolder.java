package com.noleme.flow.connect.commons;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.nio.file.Path;

/**
 * A folder that steps read and write in, and can't leave.
 */
public record FilesFolder(@JsonPropertyDescription("The path of the folder on the machine that runs the flows. Steps can't reach files outside it") Path path)
{
    /**
     * @param name of a file or of a directory. It may come from anywhere, such as an archive
     * @throws IllegalArgumentException if it leads out
     */
    public Path at(Object name)
    {
        try {
            return FlowFile.within(this.path).transform(name.toString());
        }
        catch (Exception e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }
}
