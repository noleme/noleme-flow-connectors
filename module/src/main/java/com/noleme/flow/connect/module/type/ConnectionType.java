package com.noleme.flow.connect.module.type;

import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;

/**
 * How a module gets what its steps need from what a file tells.
 *
 * @param description what it leads to, in words
 * @param settings an address, for instance, and the names of its {@linkplain Secret secrets}: only data
 * @param <R> what the module needs. It is closed once the run is over, if it is {@link AutoCloseable}
 */
public record ConnectionType<R, C extends Record>(String description, Class<C> settings, Opening<R, C> opening)
{
    @FunctionalInterface
    public interface Opening<R, C>
    {
        /**
         * Prepares a client, without asking anything of the other side: checking a flow does it too.
         */
        R open(C settings, SecretResolver secrets) throws Exception;
    }
}
