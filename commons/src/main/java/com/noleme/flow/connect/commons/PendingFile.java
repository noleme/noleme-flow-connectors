package com.noleme.flow.connect.commons;

import com.noleme.flow.actor.transformer.Transformer;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A file that several steps write, such as the items of a stream. It takes its name when it is committed: closing it before
 * that deletes what was written, so a run that fails leaves the previous file as it was.
 * <p>
 * Meanwhile, its content is in a file next to it, {@code <name>.<uuid>.tmp}, which only stays if the JVM is killed.
 */
public final class PendingFile implements AutoCloseable
{
    private final Path target;
    private final Path temporary;
    private final OutputStream out;
    /* How many additions were started and not ended: one that fails may leave a part of itself in the file */
    private int unfinished;
    private boolean ended;

    private static final Pattern TEMPORARY = Pattern.compile(".+\\.\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}\\.tmp");

    public PendingFile(Path target) throws Exception
    {
        this(target, out -> out);
    }

    /**
     * @param through what the content goes through, e.g. {@code GZIPOutputStream::new}
     */
    public PendingFile(Path target, Transformer<OutputStream, OutputStream> through) throws Exception
    {
        Files.createDirectories(target.toAbsolutePath().getParent());
        this.target = target;
        /* A name of its own: two runs may write the same target at once */
        this.temporary = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".tmp");

        /* An item may be a short line: a write to the disk for each is slow */
        var file = new BufferedOutputStream(Files.newOutputStream(this.temporary));
        try {
            this.out = through.transform(file);
        }
        /* The caller has nothing to close */
        catch (Throwable e) {
            try (file) {
                Files.deleteIfExists(this.temporary);
            }
            catch (IOException failure) {
                e.addSuppressed(failure);
            }
            throw e;
        }
    }

    /**
     * Adds some content, in a single piece: concurrent items may call this, and what they add isn't mixed up.
     *
     * @return how many bytes it added
     */
    public synchronized int append(byte[] content) throws IOException
    {
        this.start();
        this.out.write(content);
        this.unfinished--;
        return content.length;
    }

    /**
     * Same as {@link #append(byte[])}, followed by a line break.
     */
    public synchronized int appendLine(byte[] content) throws IOException
    {
        this.start();
        this.out.write(content);
        this.out.write('\n');
        this.unfinished--;
        return content.length + 1;
    }

    /**
     * Adds what is left to read of a stream. If that fails halfway, the file can't be committed.
     */
    public synchronized long append(InputStream content) throws IOException
    {
        this.start();
        long size = content.transferTo(this.out);
        this.unfinished--;
        return size;
    }

    /**
     * Ends the file and gives it its name.
     *
     * @return its path
     * @throws IOException also if something was only added in part, even if the flow went on after that failure
     */
    public synchronized Path commit() throws IOException
    {
        this.end();
        return Files.move(this.temporary, this.target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Ends the file and opens what it holds, for a step that sends it elsewhere: without a commit, nothing is left of the
     * file once it is closed.
     *
     * @throws IOException also if something was only added in part, as for {@link #commit()}
     */
    public synchronized InputStream read() throws IOException
    {
        this.end();
        return Files.newInputStream(this.temporary);
    }

    @Override
    public synchronized void close() throws IOException
    {
        this.ended = true;
        try {
            this.out.close();
        }
        /* There is none left once it is committed */
        finally {
            Files.deleteIfExists(this.temporary);
        }
    }

    /**
     * Tells whether a file is the content of another one that is still being written.
     */
    static boolean isTemporary(Path file)
    {
        return TEMPORARY.matcher(file.getFileName().toString()).matches();
    }

    private void start() throws IOException
    {
        /* What wraps the file may take it without a word, and lose it */
        if (this.ended)
            throw new IOException(this.target + " is already written: nothing can be added to it");
        this.unfinished++;
    }

    private void end() throws IOException
    {
        if (this.unfinished > 0)
            throw new IOException("a part of " + this.target + " is missing: writing it failed halfway");
        this.ended = true;
        /* This writes what was held back, so it can fail halfway as well */
        this.unfinished++;
        this.out.close();
        this.unfinished--;
    }
}
