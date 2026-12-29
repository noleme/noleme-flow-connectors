package com.noleme.flow.connect.module.graph;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.connect.module.internal.check.Catalogue;
import com.noleme.flow.connect.module.internal.check.FlowCheck;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.internal.describe.Describer;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.variable.VariableProvider;
import com.noleme.flow.connect.module.variable.VariableRegistry;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The types of steps that an application lets its flow files use: where all that is done with a {@link FlowDefinition} starts. It
 * is made once and shared by threads, as it holds no resource.
 * <p>
 * A flow can be a step of another too, of the type {@code flows.name}: see {@link #with}. Those that a flow uses, and the
 * connections that it shares ({@link FlowDefinition#within}), have to be there for all of what follows.
 */
public final class FlowTypes
{
    private final Catalogue catalogue;

    /** What every file has, such as {@code flow.collect}. It may be given a {@link Watcher}, to follow a run. */
    public static final FlowModule<Watcher> FLOW = CoreModule.FLOW;

    /**
     * @throws IllegalArgumentException if two types or two variables have the same name, or if a type has settings that aren't data
     */
    public FlowTypes(List<FlowModule<?>> modules)
    {
        this(modules, List.of());
    }

    /**
     * @param variables those that the application adds to the ones of the modules
     * @throws IllegalArgumentException if two types or two variables have the same name, or if a type has settings that aren't data
     */
    public FlowTypes(List<FlowModule<?>> modules, List<VariableProvider> variables)
    {
        this(Catalogue.of(Stream.concat(Stream.of(FLOW), modules.stream()).toList(), variables));
    }

    private FlowTypes(Catalogue catalogue)
    {
        this.catalogue = catalogue;
    }

    /**
     * The same, with flows that others can have as a step, as a slice: each is the type {@code flows.name}. What a run of it would be
     * given are the inputs of the step, and what it collects are its outputs.
     *
     * @param flows by name
     */
    public FlowTypes with(Map<String, FlowDefinition> flows)
    {
        return new FlowTypes(this.catalogue.with(flows));
    }

    /** What a UI needs to offer them. */
    public List<ModuleDescription> describe()
    {
        return Describer.describe(this.catalogue);
    }

    /** What settings can use without asking the run for it: those of the modules, then those of the application. */
    public VariableRegistry variables()
    {
        return this.catalogue.variables();
    }

    /**
     * Looks at a flow, once for all that is asked of it afterwards.
     */
    public Checked check(FlowDefinition flow)
    {
        return new Checked(FlowCheck.of(flow, this.catalogue), this.catalogue, Optional.empty());
    }

    /**
     * Everything that is wrong with a connection, whether or not a step uses it.
     */
    public List<Problem> check(FlowDefinition.Connection connection)
    {
        return this.catalogue.check(connection);
    }
}
