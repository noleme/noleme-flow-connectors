package com.noleme.flow.connect.s3.slice;

import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.connect.s3.FlowS3;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Collection;

/**
 * Writes the items of a stream to a single object, one per line, and gives its location. They go through a temporary file, so
 * the object may be larger than the memory, and is only written once the stream is over.
 * <p>
 * The lines are in the order in which the items get there: that of the stream, unless it has a {@code setMaxParallelism}.
 */
public final class S3WriteLinesToObject extends Slice<FlowOut<byte[]>, FlowOut<S3Location>>
{
    private final S3Client client;
    private final Path scratch;
    private final FlowOut<S3Location> target;
    private final Transformer<OutputStream, OutputStream> through;

    /**
     * @param scratch the directory of the temporary file, which is deleted at the end
     * @param through what the lines go through, e.g. {@code GZIPOutputStream::new}, or {@code out -> out} for nothing
     */
    public S3WriteLinesToObject(S3Client client, Path scratch, FlowOut<S3Location> target, Transformer<OutputStream, OutputStream> through)
    {
        super("write lines to object");
        this.client = client;
        this.scratch = scratch;
        this.target = target;
        this.through = through;
    }

    @Override
    protected FlowOut<S3Location> define(FlowOut<byte[]> lines)
    {
        var file = this.target.open(_ -> new PendingFile(this.scratch.resolve("object"), this.through));
        var written = lines
            .join(file, (line, out) -> out.appendLine(line))
            .accumulate(Collection::size)
        ;
        return file.waitFor(written)
            .open(PendingFile::read)
            .join(this.target, FlowS3.writeStream(this.client))
        ;
    }
}
