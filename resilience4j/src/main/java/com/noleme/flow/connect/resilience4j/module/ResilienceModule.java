package com.noleme.flow.connect.resilience4j.module;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.type.WrapperType;
import com.noleme.flow.connect.resilience4j.wrapper.ResilienceBreaker;
import com.noleme.flow.connect.resilience4j.wrapper.ResilienceLimit;
import com.noleme.flow.connect.resilience4j.wrapper.ResilienceRetry;

import java.util.List;
import java.util.Optional;

/**
 * What a step does when the other side is slow, or down. It has no step of its own: those of any module can be called through these.
 */
public record ResilienceModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "resilience");
    }

    @Override
    public String description()
    {
        return "Wraps a step to handle slow or failing calls: retries, a time limit, and a circuit breaker.\n\nIt has no steps of its own: its wrappers go around the steps of any module.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M12 3l8 3v6c0 4.5-3 7.5-8 9-5-1.5-8-4.5-8-9V6zM8.5 12l2.5 2.5 4.5-5"));
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        return List.of();
    }

    @Override
    public List<WrapperType> wrappers()
    {
        return List.of(
            WrapperType.of("limit", "Fails a step that takes longer than a given time", ResilienceLimit.class),
            WrapperType.of("breaker", "Stops calling a step that keeps failing, for a while", ResilienceBreaker.class),
            WrapperType.of("retry", "Calls a step again after a failure", ResilienceRetry.class)
        );
    }
}
