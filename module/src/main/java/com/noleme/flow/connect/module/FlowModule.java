package com.noleme.flow.connect.module;

import com.noleme.flow.connect.module.internal.Services;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.module.type.WrapperType;
import com.noleme.flow.connect.module.variable.VariableProvider;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Declares types of steps for flow files. It holds no resource: each build of a flow is given its own.
 * <p>
 * A library that has one tells it in {@code META-INF/services/com.noleme.flow.connect.module.FlowModule}, for applications to
 * find it with {@link #all}. It then needs a constructor without parameters.
 *
 * @param <R> what its steps need, such as a client, a record of several, or {@link None}
 */
public interface FlowModule<R>
{
    /**
     * Comes before the names of its types, as in {@code s3.list}. It is always the same, whatever the application.
     */
    ModuleName name();

    /**
     * What it is for, in Markdown, for who picks a step in a UI. A list of modules only shows its first paragraph: one short sentence.
     */
    String description();

    default Optional<Pictogram> pictogram()
    {
        return Optional.empty();
    }

    Class<R> needs();

    List<NodeType<R, ?>> types();

    /**
     * Ways of calling a step, which those of any module can have. Of several on a step, each goes around those that are declared
     * before it, those of a former module included.
     */
    default List<WrapperType> wrappers()
    {
        return List.of();
    }

    /**
     * Values that any setting can use, whatever its module, as in {@code ${shop.season}}. Unlike those of types and wrappers, their names are
     * whole: they start with the name of the module, for no other one to have them.
     */
    default List<VariableProvider> variables()
    {
        return List.of();
    }

    /**
     * How what its steps need is made from a connection that a file describes, whose type is the name of this module. Without it,
     * only the application can give it.
     */
    default Optional<ConnectionType<R, ?>> connection()
    {
        return Optional.empty();
    }

    /**
     * Those that the libraries of the application declare. They are sorted by name: the order of the class path changes neither a menu,
     * nor what goes around what. One that can't be loaded is logged and left out: a flow that has its steps is told that there is no
     * such type.
     */
    static List<FlowModule<?>> all()
    {
        return in(Thread.currentThread().getContextClassLoader());
    }

    /**
     * As {@link #all}, for libraries that an application loads by itself.
     *
     * @param libraries finds those of its parents too
     */
    static List<FlowModule<?>> in(ClassLoader libraries)
    {
        return Services.all(ServiceLoader.load(FlowModule.class, libraries)).stream()
            .<FlowModule<?>>map(module -> module)
            .sorted(Comparator.comparing(module -> module.name().inFiles()))
            .toList()
        ;
    }

    /**
     * What its steps use in the flow of one build. The caller owns it, and closes it.
     */
    default Resource<R> with(R resource)
    {
        return new Resource<>(this, Optional.empty(), resource);
    }

    /**
     * @param connection the steps that it is for. Empty for all those of the module that have no other
     */
    record Resource<R>(FlowModule<R> module, Optional<String> connection, R value)
    {
        public Resource
        {
            Objects.requireNonNull(value, "value cannot be null");
        }
    }
}
