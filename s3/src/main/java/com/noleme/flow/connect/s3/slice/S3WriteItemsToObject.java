package com.noleme.flow.connect.s3.slice;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.s3.S3Location;
import com.noleme.flow.slice.Slice;
import software.amazon.awssdk.services.s3.S3Client;

import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

/**
 * {@link S3WriteLinesToObject}, for items of any type: texts and bytes are written as they are, anything else as JSON. The temporary file is in
 * the directory that the system has for them.
 */
public final class S3WriteItemsToObject extends Slice<S3WriteItemsToObject.Lines, FlowOut<S3Location>>
{
    private final S3Client client;
    private final boolean gzip;

    /** @param lines the items, each of which makes a line */
    public record Lines(FlowOut<?> lines, FlowOut<S3Location> to) {}

    public S3WriteItemsToObject(
        S3Client client,
        @JsonPropertyDescription("Compresses the file with gzip") @JsonProperty(defaultValue = "false") boolean gzip
    )
    {
        super("write items to object");
        this.client = client;
        this.gzip = gzip;
    }

    @Override
    protected FlowOut<S3Location> define(Lines in)
    {
        var scratch = Path.of(System.getProperty("java.io.tmpdir"));
        return in.lines()
            .pipe(Items::bytes).name("line")
            .pipe(new S3WriteLinesToObject(this.client, scratch, in.to(), this.gzip ? GZIPOutputStream::new : out -> out))
        ;
    }
}
