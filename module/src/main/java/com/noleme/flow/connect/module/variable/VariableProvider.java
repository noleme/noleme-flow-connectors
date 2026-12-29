package com.noleme.flow.connect.module.variable;

import java.util.Optional;

/**
 * A value that any setting can use without asking the run for it, as in {@code ${now.date}}. A module declares its own, and an application
 * can add others: see {@link VariableRegistry}.
 */
public interface VariableProvider
{
    /** What it is between the braces: words with dots, the first of which tells whose it is, as in {@code shop.season}. No other variable has it. */
    String name();

    /** What it is, in a sentence, for who writes a flow. */
    String description();

    /**
     * One of its values, that a flow is checked with before it runs: a text, a {@link java.math.BigDecimal} or a {@link java.time.LocalDate}. The
     * others are of the same class.
     */
    Object example();

    /**
     * Its value for a run. This may be asked several times for the same one.
     *
     * @return empty if that run has none, which refuses it
     */
    Optional<?> valueFor(RunContext run);
}
