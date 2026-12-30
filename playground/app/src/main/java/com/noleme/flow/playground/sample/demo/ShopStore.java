package com.noleme.flow.playground.sample.demo;

import io.quarkus.runtime.util.ClassPathUtils;
import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

/** The files of the shop, in memory. It keeps those that it starts with, and the latest of the others. */
@Singleton
final class ShopStore
{
    /* By bucket and key, with a slash between them */
    private final NavigableMap<String, Stored> files = new TreeMap<>();

    static final int LARGEST = 1024 * 1024;
    private static final int MOST_FILES = 200;
    private static final long MOST_BYTES = 20 * 1024 * 1024;

    /** @param isSample whether it was there from the start */
    record Stored(String bucket, String key, byte[] content, Instant at, boolean isSample)
    {
        String path()
        {
            return this.bucket + "/" + this.key;
        }
    }

    ShopStore() throws IOException
    {
        ClassPathUtils.consumeAsPaths("demo/store", root -> {
            try (var all = Files.walk(root)) {
                all.filter(Files::isRegularFile).forEach(file -> this.addSample(root.relativize(file).toString().replace('\\', '/'), file));
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    synchronized Optional<Stored> find(String bucket, String key)
    {
        return Optional.ofNullable(this.files.get(bucket + "/" + key));
    }

    /** In the order of their keys. */
    synchronized List<Stored> under(String bucket, String prefix)
    {
        var start = bucket + "/" + prefix;
        return this.files.tailMap(start, true).values().stream().takeWhile(file -> file.path().startsWith(start)).toList();
    }

    /** What flows wrote, the latest first. */
    synchronized List<Stored> latest(int most)
    {
        return this.written().stream().sorted(Comparator.comparing(Stored::at).reversed()).limit(most).toList();
    }

    synchronized void put(String bucket, String key, byte[] content)
    {
        var file = new Stored(bucket, key, content, Instant.now().truncatedTo(ChronoUnit.MILLIS), false);
        this.files.put(file.path(), file);
        while (this.written().size() > MOST_FILES || this.written().stream().mapToLong(one -> one.content().length).sum() > MOST_BYTES)
            this.files.remove(this.written().stream().min(Comparator.comparing(Stored::at)).orElseThrow().path());
    }

    /** @return whether there was none */
    synchronized boolean putIfAbsent(String bucket, String key, byte[] content)
    {
        if (this.find(bucket, key).isPresent())
            return false;
        this.put(bucket, key, content);
        return true;
    }

    synchronized void remove(String bucket, String key)
    {
        this.files.remove(bucket + "/" + key);
    }

    private Collection<Stored> written()
    {
        return this.files.values().stream().filter(file -> !file.isSample()).toList();
    }

    private void addSample(String path, Path file)
    {
        try {
            var parts = path.split("/", 2);
            this.files.put(path, new Stored(parts[0], parts[1], Files.readAllBytes(file), Instant.now().truncatedTo(ChronoUnit.MILLIS), true));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
