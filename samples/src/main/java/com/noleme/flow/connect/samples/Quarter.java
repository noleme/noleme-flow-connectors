package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableProvider;

import java.time.temporal.IsoFields;
import java.util.Optional;

/**
 * A variable of an application, which the settings of its flows can use.
 */
public record Quarter() implements VariableProvider
{
    @Override
    public String name()
    {
        return "acme.quarter";
    }

    @Override
    public String description()
    {
        return "The quarter of the run";
    }

    @Override
    public Object example()
    {
        return "2026-Q4";
    }

    @Override
    public Optional<?> valueFor(RunContext run)
    {
        return Optional.of(run.at().getYear() + "-Q" + run.at().get(IsoFields.QUARTER_OF_YEAR));
    }
}
