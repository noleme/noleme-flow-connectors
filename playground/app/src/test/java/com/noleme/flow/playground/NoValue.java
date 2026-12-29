package com.noleme.flow.playground;

import com.noleme.flow.connect.module.variable.RunContext;
import com.noleme.flow.connect.module.variable.VariableProvider;
import jakarta.inject.Singleton;

import java.util.Optional;

/** A variable that an application adds as a bean, and that no run has a value for. */
@Singleton
public final class NoValue implements VariableProvider
{
    @Override
    public String name()
    {
        return "test.nothing";
    }

    @Override
    public String description()
    {
        return "Never there";
    }

    @Override
    public Object example()
    {
        return "something";
    }

    @Override
    public Optional<?> valueFor(RunContext run)
    {
        return Optional.empty();
    }
}
