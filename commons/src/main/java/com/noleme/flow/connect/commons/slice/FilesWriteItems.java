package com.noleme.flow.connect.commons.slice;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.FilesFolder;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.slice.Slice;

import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

/**
 * {@link FilesWriteLines}, for items of any type: texts and bytes are written as they are, anything else as JSON.
 */
public final class FilesWriteItems extends Slice<FilesWriteItems.Lines, FlowOut<Path>>
{
    private final FilesFolder folder;
    private final boolean gzip;

    /**
     * @param lines the items, each of which makes a line
     * @param name that of the file, in the folder
     */
    public record Lines(FlowOut<?> lines, FlowOut<?> name) {}

    public FilesWriteItems(
        FilesFolder folder,
        @JsonPropertyDescription("Compresses the file with gzip") @JsonProperty(defaultValue = "false") boolean gzip
    )
    {
        super("write items");
        this.folder = folder;
        this.gzip = gzip;
    }

    @Override
    protected FlowOut<Path> define(Lines in)
    {
        var file = in.name().pipe(this.folder::at).name("file");
        return in.lines()
            .pipe(Items::bytes).name("line")
            .pipe(new FilesWriteLines(file, this.gzip ? GZIPOutputStream::new : out -> out))
        ;
    }
}
