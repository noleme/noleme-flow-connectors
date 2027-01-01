package com.noleme.flow.connect.module.internal.describe;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.description.ConnectionDescription;
import com.noleme.flow.connect.module.description.ModuleDescription;
import com.noleme.flow.connect.module.description.TypeDescription;
import com.noleme.flow.connect.module.description.WrapperDescription;
import com.noleme.flow.connect.module.internal.check.Catalogue;
import com.noleme.flow.connect.module.internal.check.Catalogue.Declared;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.FlowCheck;
import com.noleme.flow.connect.module.internal.check.Ports;
import com.noleme.flow.connect.module.internal.settings.Schemas;
import com.noleme.flow.connect.module.item.Failed;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.Kind;
import com.noleme.flow.connect.module.type.NodeType.Port;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Tells a UI all that the steps of a file can be.
 */
public final class Describer
{
    private final Catalogue catalogue;
    private final Map<String, CheckedFlow> flows = new LinkedHashMap<>();
    /* The classes of all that can be linked. Once for all, as each input of each type looks through them */
    private final List<Class<?>> given;

    private static final Pictogram FLOWS_PICTOGRAM = new Pictogram("M4 5h6v5H4zM14 14h6v5h-6zM10 7.5h3.5a2 2 0 0 1 2 2V14");

    private Describer(Catalogue catalogue)
    {
        this.catalogue = catalogue;
        catalogue.flows().keySet().forEach(type -> this.flows.put(type, FlowCheck.of(type, catalogue)));
        this.given = Stream.of(
                catalogue.types().values().stream().flatMap(declared -> declared.type().outputs().stream()),
                this.flows.values().stream().flatMap(flow -> flow.ports().outputs().stream()),
                Stream.of(new Port("failed", Failed.class))
            )
            .flatMap(ports -> ports)
            .<Class<?>>map(Port::type)
            .distinct()
            .toList()
        ;
    }

    public static List<ModuleDescription> describe(Catalogue catalogue)
    {
        return new Describer(catalogue).modules();
    }

    private List<ModuleDescription> modules()
    {
        var modules = this.catalogue.modules().values().stream().map(this::describe);
        if (this.flows.isEmpty())
            return modules.toList();
        var types = this.flows.entrySet().stream().map(flow -> this.describe(flow.getKey(), flow.getValue())).toList();
        return Stream.concat(modules, Stream.of(
            new ModuleDescription(FlowDefinition.FLOWS, "The saved flows, each usable as a step of another flow.", Optional.of(FLOWS_PICTOGRAM), Optional.empty(), types, List.of())
        )).toList();
    }

    private ModuleDescription describe(FlowModule<?> module)
    {
        return new ModuleDescription(
            module.name().inFiles(),
            module.description(),
            module.pictogram(),
            module.connection().map(type -> new ConnectionDescription(module.name().inFiles(), type.description(), Schemas.of(type.settings()))),
            this.catalogue.types().entrySet().stream()
                .filter(entry -> entry.getValue().module().equals(module))
                .map(entry -> this.describe(entry.getKey(), entry.getValue()))
                .toList(),
            module.wrappers().stream().map(type -> new WrapperDescription(module.name().inFiles() + "." + type.name(), type.description(), type.made().schema(None.class))).toList()
        );
    }

    private TypeDescription describe(String name, Declared<?, ?> declared)
    {
        var type = declared.type();
        return new TypeDescription(
            name,
            type.description(),
            type.kind(),
            this.inputs(type.inputs(), false),
            outputs(type.outputs()),
            declared.schema(),
            type.kind().options(),
            declared.takesConnection() ? Optional.of(declared.module().name().inFiles()) : Optional.empty()
        );
    }

    /** Its settings are what its runs are given. */
    private TypeDescription describe(String type, CheckedFlow flow)
    {
        Ports ports = flow.ports();
        var settings = Schemas.of(None.class);
        var required = settings.putArray("required");
        flow.inputs().forEach((key, asked) -> {
            ((ObjectNode) settings.get("properties")).set(key, asked.input().schema());
            if (asked.input().byDefault().isEmpty())
                required.add(key);
        });
        return new TypeDescription(
            type,
            flow.definition().description().orElse(""),
            Kind.SLICE,
            this.inputs(ports.inputs(), true),
            outputs(ports.outputs()),
            settings,
            List.of(),
            Optional.empty()
        );
    }

    private List<TypeDescription.Input> inputs(List<Port> inputs, boolean areSettings)
    {
        return inputs.stream()
            .map(input -> new TypeDescription.Input(input.name(), input.type(), this.given.stream().filter(type -> input.accepts(new Port("", type))).toList(), areSettings))
            .toList()
        ;
    }

    private static List<TypeDescription.Output> outputs(List<Port> outputs)
    {
        return outputs.stream().map(output -> new TypeDescription.Output(output.name(), output.type())).toList();
    }
}
