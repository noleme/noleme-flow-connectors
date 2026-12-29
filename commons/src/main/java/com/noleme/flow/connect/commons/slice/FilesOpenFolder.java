package com.noleme.flow.connect.commons.slice;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.connect.commons.FilesFolder;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.slice.Slice;

/**
 * {@link FilesOpenAll}, for a folder that is known.
 */
public final class FilesOpenFolder extends Slice<Void, Contents>
{
    private final FilesFolder folder;
    private final String glob;
    private final int atOnce;

    public FilesOpenFolder(
        FilesFolder folder,
        @JsonPropertyDescription("Which files to read: `*.csv` in the folder itself, or `**.csv` in subfolders too") @JsonProperty(defaultValue = "**") String glob,
        @JsonPropertyDescription("Maximum number of files open at the same time") @JsonProperty(defaultValue = "1") @Limits(min = 1, max = 64) int atOnce
    )
    {
        super("open folder");
        this.folder = folder;
        this.glob = glob;
        this.atOnce = atOnce;
    }

    @Override
    protected Contents define(Void none)
    {
        return Flow.from(this.folder::path).name("folder").pipe(new FilesOpenAll(this.glob, this.atOnce));
    }
}
