package com.noleme.flow.connect.module.settings;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * Stands for a secret in the settings of a connection, as in {@code password: { secret: SHOP_PASSWORD }}. A file only tells its
 * name: a {@link com.noleme.flow.connect.module.secret.SecretResolver} has its value.
 */
public record Secret(@JsonPropertyDescription("The name of a secret, never its value") String secret) {}
