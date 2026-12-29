package com.noleme.flow.connect.module.internal.check;


import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.core.FlowInput;
import com.noleme.flow.connect.module.internal.settings.Schemas;
import com.noleme.flow.connect.module.internal.settings.Settings;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.type.WrapperType;
import com.noleme.flow.connect.module.variable.VariableProvider;
import com.noleme.flow.connect.module.variable.VariableRegistry;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.stream.Stream;

/**
 * All that the steps of a file can be, by the names that the file uses.
 *
 * @param types such as {@code s3.list}
 * @param wrappers such as {@code resilience.retry}, in the order in which they go around a step
 * @param variables what the settings can use beside the inputs, such as {@code now.date}
 * @param flows those that others can have as a step, such as {@code flows.orders}
 */
public record Catalogue(
    Map<String, FlowModule<?>> modules,
    Map<String, Declared<?, ?>> types,
    SequencedMap<String, WrapperType> wrappers,
    VariableRegistry variables,
    Map<String, FlowDefinition> flows
)
{
    public record Declared<R, C extends Record>(FlowModule<R> module, NodeType<R, C> type)
    {
        /** Whether it is made with what its module needs. */
        public boolean needsResource()
        {
            return this.type.step().map(step -> step.made().takes(this.module.needs())).orElse(true);
        }

        public boolean takesConnection()
        {
            return this.needsResource() && this.module.connection().isPresent();
        }

        /**
         * @throws IllegalArgumentException if a setting isn't data
         */
        public ObjectNode schema()
        {
            return this.type.step().map(step -> step.made().schema(this.module.needs())).orElseGet(() -> Schemas.of(this.type.settings()));
        }

        /** @param config may be null */
        @SuppressWarnings("unchecked")
        public Settings<C> read(ObjectNode config)
        {
            return this.type.step()
                .map(step -> (Settings<C>) step.made().read(this.module.needs(), config))
                .orElseGet(() -> Settings.read(this.type.settings(), config))
            ;
        }
    }

    /**
     * @param variables those that no module declares
     * @throws IllegalArgumentException if two types or two variables have the same name, or if a type has settings that aren't data
     */
    public static Catalogue of(List<FlowModule<?>> modules, List<VariableProvider> variables)
    {
        var registry = new VariableRegistry(Stream.concat(modules.stream().flatMap(module -> module.variables().stream()), variables.stream()).toList());
        var all = new Catalogue(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>(), registry, Map.of());
        modules.forEach(all::add);
        return new Catalogue(Collections.unmodifiableMap(all.modules), Collections.unmodifiableMap(all.types), Collections.unmodifiableSequencedMap(all.wrappers), registry, Map.of());
    }

    private <R> void add(FlowModule<R> module)
    {
        var name = module.name().inFiles();
        if (name.equals(FlowDefinition.FLOWS))
            throw new IllegalArgumentException("a module can't be named " + FlowDefinition.FLOWS + ": it is for flows that are used as a step");
        if (this.modules.put(name, module) != null)
            throw new IllegalArgumentException("two modules are named " + name);
        /* Refuses what isn't data as the application starts */
        module.connection().ifPresent(connection -> Schemas.of(connection.settings()));
        for (NodeType<R, ?> type : module.types())
        {
            var declared = new Declared<>(module, type);
            declared.schema();
            if (this.types.put(name + "." + type.name(), declared) != null)
                throw new IllegalArgumentException("two types are named " + name + "." + type.name());
        }
        for (var type : module.wrappers())
        {
            type.made().schema(None.class);
            if (this.wrappers.put(name + "." + type.name(), type) != null)
                throw new IllegalArgumentException("two wrappers are named " + name + "." + type.name());
        }
    }

    /** @param flows by name */
    public Catalogue with(Map<String, FlowDefinition> flows)
    {
        Map<String, FlowDefinition> all = new LinkedHashMap<>();
        flows.forEach((name, flow) -> all.put(FlowDefinition.FLOWS + "." + name, flow));
        return new Catalogue(this.modules, this.types, this.wrappers, this.variables, Collections.unmodifiableMap(all));
    }

    public Optional<Declared<?, ?>> declared(FlowDefinition.Step step)
    {
        return Optional.ofNullable(step.type()).map(this.types::get);
    }

    /** Whether a run is asked for its value. */
    boolean isInput(FlowDefinition.Step step)
    {
        return this.declared(step).filter(one -> FlowInput.class.isAssignableFrom(one.type().settings())).isPresent();
    }

    /** @param step it may have no type yet */
    Optional<FlowDefinition> flow(FlowDefinition.Step step)
    {
        return Optional.ofNullable(step.type()).map(this.flows::get);
    }

    /** The flows that one uses, those of the flows it uses too, by their type. */
    public Map<String, FlowDefinition> usedBy(FlowDefinition flow)
    {
        Map<String, FlowDefinition> used = new LinkedHashMap<>();
        var left = new ArrayDeque<>(List.of(flow));
        while (!left.isEmpty())
        {
            for (var step : left.poll().steps().values())
                this.flow(step).filter(other -> used.putIfAbsent(step.type(), other) == null).ifPresent(left::add);
        }
        return used;
    }

    /** What is wrong with a connection, whether or not a step uses it. */
    public List<Problem> check(FlowDefinition.Connection connection)
    {
        if (connection.type() == null)
            return List.of(Problem.ofFlow("has no type"));
        return Optional.ofNullable(this.modules.get(connection.type())).flatMap(FlowModule::connection)
            .map(type -> switch (Settings.read(type.settings(), connection.config())) {
                case Settings.Read<?> _ -> List.<Problem>of();
                case Settings.Refused<?>(var problems) -> problems;
            })
            .orElseGet(() -> List.of(Problem.ofFlow("there is no connection of the type " + connection.type())))
        ;
    }
}
