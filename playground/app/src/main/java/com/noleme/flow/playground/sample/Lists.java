package com.noleme.flow.playground.sample;

import org.eclipse.microprofile.config.Config;

import java.util.List;
import java.util.stream.StreamSupport;

/**
 * The lists of the configuration.
 */
final class Lists
{
    private Lists() {}

    /**
     * What the nearest file has of a list. Quarkus merges those of all files, entry by entry: a short one would end with what is left of the next one.
     *
     * @param name that of its property
     * @param merged what Quarkus gives
     */
    static <T> List<T> nearest(Config config, String name, List<T> merged)
    {
        return StreamSupport.stream(config.getConfigSources().spliterator(), false)
            .mapToInt(source -> (int) source.getPropertyNames().stream().filter(one -> one.startsWith(name + "[")).map(one -> one.substring(0, one.indexOf(']', name.length()))).distinct().count())
            .filter(size -> size > 0)
            .boxed()
            .findFirst()
            .map(size -> merged.subList(0, Math.min(size, merged.size())))
            .orElse(merged)
        ;
    }
}
