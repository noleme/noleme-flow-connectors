package com.noleme.flow.playground.engine.library;

import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** The classes of the JAR of a custom module, with those that it needs. What the playground has too is always the playground's. */
final class Library extends URLClassLoader
{
    Library(Path jar, ClassLoader playground) throws MalformedURLException
    {
        super(jar.getFileName().toString(), new URL[] { jar.toUri().toURL() }, playground);
    }
}
