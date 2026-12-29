package com.noleme.flow.connect.module.secret;

import java.util.Optional;

/**
 * Finds the value of a secret by its name.
 */
@FunctionalInterface
public interface SecretResolver
{
    /** Empty if it isn't there, or if it is blank. */
    Optional<String> find(String key);

    /**
     * @throws IllegalArgumentException if it isn't there
     */
    default String require(String key)
    {
        return this.find(key).orElseThrow(() -> new IllegalArgumentException("there is no secret " + key));
    }
}
