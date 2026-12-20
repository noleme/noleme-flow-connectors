package com.noleme.flow.connect.archive;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Archives made in memory.
 */
public final class Archives
{
    private Archives() {}

    public static ArchivedFile file(String name, String content)
    {
        return new ArchivedFile(name, content.getBytes());
    }

    /* Padded as tar does by default: there is a lot after the end */
    public static byte[] tar(List<ArchivedFile> files) throws IOException
    {
        return tar(files, 10_240);
    }

    static byte[] tar(List<ArchivedFile> files, int blockSize) throws IOException
    {
        var out = new ByteArrayOutputStream();
        try (var tar = new TarArchiveOutputStream(out, blockSize)) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (var file : files)
            {
                var entry = new TarArchiveEntry(file.name());
                entry.setSize(file.content().length);
                tar.putArchiveEntry(entry);
                tar.write(file.content());
                tar.closeArchiveEntry();
            }
        }
        return out.toByteArray();
    }

    /* What it says of a file comes after it */
    public static byte[] zip(List<ArchivedFile> files) throws IOException
    {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (var file : files)
            {
                zip.putNextEntry(new ZipEntry(file.name()));
                zip.write(file.content());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /* What it says of a file comes before it, and nothing is compressed */
    static byte[] storedZip(List<ArchivedFile> files) throws IOException
    {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (var file : files)
            {
                var checksum = new CRC32();
                checksum.update(file.content());
                var entry = new ZipEntry(file.name());
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(file.content().length);
                entry.setCrc(checksum.getValue());
                zip.putNextEntry(entry);
                zip.write(file.content());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
