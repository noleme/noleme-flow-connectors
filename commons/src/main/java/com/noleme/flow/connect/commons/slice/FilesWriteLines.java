package com.noleme.flow.connect.commons.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.slice.Slice;

import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Collection;

/**
 * Writes the items of a stream to a single file, one per line, and gives its path. The file takes its name once the stream is
 * over: if the run fails before that, a previous file stays as it was.
 * <p>
 * The lines are in the order in which the items get there: that of the stream, unless it has a {@code setMaxParallelism}.
 */
public final class FilesWriteLines extends Slice<FlowOut<byte[]>, FlowOut<Path>>
{
    private final FlowOut<Path> target;
    private final Transformer<OutputStream, OutputStream> through;

    /**
     * @param target where the file goes: outside of the stream, or in the one around it, for a file per item of that one
     */
    public FilesWriteLines(FlowOut<Path> target)
    {
        this(target, out -> out);
    }

    /**
     * @param target where the file goes: outside of the stream, or in the one around it, for a file per item of that one
     * @param through what the lines go through, e.g. {@code GZIPOutputStream::new}
     */
    public FilesWriteLines(FlowOut<Path> target, Transformer<OutputStream, OutputStream> through)
    {
        super("write lines");
        this.target = target;
        this.through = through;
    }

    @Override
    protected FlowOut<Path> define(FlowOut<byte[]> lines)
    {
        var file = this.target.open(path -> new PendingFile(path, this.through));
        var written = lines
            .join(file, (line, out) -> out.appendLine(line))
            .accumulate(Collection::size)
        ;
        return file.waitFor(written).pipe(PendingFile::commit);
    }
}
