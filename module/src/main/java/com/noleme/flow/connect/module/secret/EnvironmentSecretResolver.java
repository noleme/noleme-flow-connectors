package com.noleme.flow.connect.module.secret;

import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Reads secrets from the variables of the process whose names start with a prefix: with {@code FLOW_SECRET_}, the secret
 * {@code SHOP_PASSWORD} is in {@code FLOW_SECRET_SHOP_PASSWORD}. The prefix keeps the variables that the process has for itself
 * out of reach of who writes a flow.
 */
public final class EnvironmentSecretResolver implements SecretResolver
{
    private final String prefix;
    private final UnaryOperator<String> variables;

    public EnvironmentSecretResolver(String prefix)
    {
        this(prefix, System::getenv);
    }

    EnvironmentSecretResolver(String prefix, UnaryOperator<String> variables)
    {
        this.prefix = Objects.requireNonNull(prefix, "prefix cannot be null");
        this.variables = variables;
        if (prefix.isBlank())
            throw new IllegalArgumentException("prefix cannot be blank: every variable of the process would be a secret");
    }

    @Override
    public Optional<String> find(String key)
    {
        return Optional.ofNullable(this.variables.apply(this.prefix + key)).filter(value -> !value.isBlank());
    }
}
