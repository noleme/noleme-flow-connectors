package com.noleme.flow.connect.module.secret;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reads secrets from the files of a directory, such as one that Kubernetes mounts: a file's name is that of its secret. Spaces
 * and new lines at the end aren't part of it.
 */
public final class DirectorySecretResolver implements SecretResolver
{
    private final Path directory;

    /* A key with a / could lead out of the directory */
    private static final Pattern KEY = Pattern.compile("[\\w.-]+");

    public DirectorySecretResolver(Path directory)
    {
        this.directory = Objects.requireNonNull(directory, "directory cannot be null");
    }

    @Override
    public Optional<String> find(String key)
    {
        if (!KEY.matcher(key).matches() || !Files.isRegularFile(this.directory.resolve(key)))
            return Optional.empty();
        try {
            return Optional.of(Files.readString(this.directory.resolve(key)).stripTrailing()).filter(value -> !value.isBlank());
        }
        catch (IOException e) {
            throw new UncheckedIOException("the secret " + key + " can't be read", e);
        }
    }
}
