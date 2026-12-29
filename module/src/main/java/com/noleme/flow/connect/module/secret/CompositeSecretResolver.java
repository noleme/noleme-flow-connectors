package com.noleme.flow.connect.module.secret;

import java.util.List;
import java.util.Optional;

/**
 * Asks several resolvers, in their order: the first that has a secret gives it.
 */
public record CompositeSecretResolver(List<SecretResolver> resolvers) implements SecretResolver
{
    public CompositeSecretResolver
    {
        resolvers = List.copyOf(resolvers);
    }

    @Override
    public Optional<String> find(String key)
    {
        return this.resolvers.stream().flatMap(resolver -> resolver.find(key).stream()).findFirst();
    }
}
