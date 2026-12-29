package com.noleme.flow.playground.engine.access;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Someone who signed in, for those who decide what each may do.
 *
 * @param role what the identity provider or the configuration gave them in the application, when they last came
 * @param given what an admin gave them here. The higher of both counts
 * @param workspaces the role that they were given in each, by its id
 * @param isYou whether it's whoever asks
 */
public record User(
    String id,
    String name,
    Optional<String> email,
    Optional<Role> role,
    Optional<Given> given,
    Map<String, Role> workspaces,
    Instant firstSeen,
    Instant lastSeen,
    boolean isYou
)
{
    /** @param by the name of who gave it */
    public record Given(Role role, String by, Instant at) {}
}
