package com.noleme.flow.playground.sample;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A flow of the configuration.
 *
 * @param name that of its file, without what comes after the dot
 */
record FlowFile(String name, String yaml)
{
    /**
     * @param path from where the application starts. If nothing is there, it's one of those that the application comes with
     * @throws IllegalStateException if there is no such file
     */
    static FlowFile read(String path)
    {
        var file = Path.of(path);
        try (var content = Files.isRegularFile(file) ? Files.newInputStream(file) : FlowFile.class.getResourceAsStream("/" + path)) {
            if (content == null)
                throw new IllegalStateException("The configuration names a flow that isn't there: " + path);
            return new FlowFile(file.getFileName().toString().replaceFirst("\\.ya?ml$", ""), new String(content.readAllBytes(), StandardCharsets.UTF_8));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
