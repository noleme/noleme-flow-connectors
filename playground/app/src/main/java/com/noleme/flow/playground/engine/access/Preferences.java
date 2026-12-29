package com.noleme.flow.playground.engine.access;

import java.util.Optional;

/**
 * What someone chose for themselves in the page, for all the browsers that they use.
 *
 * @param theme its name, which only the page knows
 * @param pageSize how many rows a table shows
 * @param tool the name of the one that the examples of requests are for. Only the page knows it too
 */
public record Preferences(String theme, boolean isDark, int pageSize, Optional<String> tool) {}
