package com.noleme.flow.playground.engine.access;

import java.util.Optional;

/**
 * Someone who signed in at least once.
 *
 * @param role the one that they have in the workspace that was asked about, if any
 */
public record Member(String id, String name, Optional<String> email, Optional<Role> role) {}
