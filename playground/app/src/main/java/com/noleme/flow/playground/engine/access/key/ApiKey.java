package com.noleme.flow.playground.engine.access.key;

import com.noleme.flow.playground.engine.access.Role;

import java.time.Instant;
import java.util.Optional;

/**
 * What a script or an agent brings in place of signing in. It acts for its owner, and never may more than they do.
 *
 * @param owner their name
 * @param role the highest one that it has anywhere
 * @param workspace the only one that it's for. Without one, it's for all those of its owner
 */
public record ApiKey(String id, String name, String owner, Role role, Optional<String> workspace, Instant madeAt, Instant expiresAt, Optional<Instant> usedAt) {}
