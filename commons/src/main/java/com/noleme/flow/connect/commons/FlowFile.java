package com.noleme.flow.connect.commons;

import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.actor.transformer.Transformer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Files. To read one, the JDK is enough: {@code path.open(Files::newInputStream)}.
 */
public final class FlowFile
{
    private FlowFile() {}

    /**
     * Writes bytes to the path they are joined with, and creates its directories if needed. The file appears once it is
     * complete: readers see either the previous one or the new one.
     *
     * @return an actor that gives the path, for what comes next
     */
    public static BiTransformer<byte[], Path, Path> write()
    {
        return (content, target) -> {
            try (var file = new PendingFile(target)) {
                file.append(content);
                return file.commit();
            }
        };
    }

    /**
     * Same as {@link #write()}, for an open stream of any size, which it reads to its end.
     */
    public static BiTransformer<InputStream, Path, Path> writeStream()
    {
        return (content, target) -> {
            try (var file = new PendingFile(target)) {
                file.append(content);
                return file.commit();
            }
        };
    }

    /**
     * Resolves the name of a file in a directory: the key of an object, or what an archive or a URI gives. One that leads out
     * of the directory, such as {@code ../../x}, fails, and so does one that is for a directory, such as {@code a/}.
     */
    public static Transformer<String, Path> within(Path directory)
    {
        var root = directory.toAbsolutePath().normalize();
        return name -> {
            var path = directory.resolve(name).normalize();
            var absolute = path.toAbsolutePath().normalize();
            if (!absolute.startsWith(root) || absolute.equals(root) || name.endsWith("/"))
                throw new IOException("'" + name + "' isn't the name of a file within " + directory);
            return path;
        };
    }

    /**
     * Lists the regular files of a directory, sorted, so that two runs go through them in the same order. Files that are
     * still being written ({@link PendingFile}) are left out.
     *
     * @param glob what to list, relative to the directory: {@code *.csv} for the directory itself, {@code **.csv} to go
     *             through its subdirectories as well, <code>**&#47;*.csv</code> for its subdirectories only
     */
    public static Transformer<Path, List<Path>> list(String glob)
    {
        var matcher = FileSystems.getDefault().getPathMatcher("glob:" + glob);
        int depth = glob.contains("**") ? Integer.MAX_VALUE : 1 + (int) glob.chars().filter(c -> c == '/').count();
        return directory -> {
            /* A directory may be a link, and only those within it aren't followed */
            var root = directory.toRealPath();
            var files = new ArrayList<Path>();
            Files.walkFileTree(root, Set.of(), depth, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
                {
                    if (file.equals(root))
                        throw new NotDirectoryException(directory.toString());
                    var name = root.relativize(file);
                    if (matcher.matches(name) && !PendingFile.isTemporary(file) && Files.isRegularFile(file))
                        files.add(directory.resolve(name));
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException
                {
                    /* Other steps may write or delete files there meanwhile */
                    if (e instanceof NoSuchFileException)
                        return FileVisitResult.CONTINUE;
                    throw e;
                }
            });
            return files.stream()
                .sorted()
                .toList()
            ;
        };
    }
}
