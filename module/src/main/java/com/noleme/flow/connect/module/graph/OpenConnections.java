package com.noleme.flow.connect.module.graph;


import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.FlowModule.Resource;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.Catalogue;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.settings.Settings;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.type.ConnectionType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The connections that the steps of a flow use. They are closed once its run is over.
 */
public final class OpenConnections implements AutoCloseable
{
    private final List<Resource<?>> given;

    private OpenConnections(List<Resource<?>> given)
    {
        this.given = List.copyOf(given);
    }

    static OpenConnections open(CheckedFlow flow, Catalogue catalogue, SecretResolver secrets)
    {
        Map<CheckedFlow.Shared, Resource<?>> open = new LinkedHashMap<>();
        List<Resource<?>> given = new ArrayList<>();
        List<Problem> problems = new ArrayList<>();
        for (var used : flow.allConnections())
        {
            var connection = used.shared().connection();
            var name = used.name();
            try {
                /* A flow and those it uses have one client for a connection that they share */
                if (!open.containsKey(used.shared()))
                    open.put(used.shared(), open(catalogue.modules().get(connection.type()), connection, secrets));
                given.add(named(name, open.get(used.shared())));
            }
            catch (InvalidFlow e) {
                e.problems().forEach(problem -> problems.add(problem.ofConnection(name)));
            }
            catch (Exception e) {
                problems.add(Problem.ofFlow(InvalidFlow.firstLine(e)).ofConnection(name));
            }
            /* An optional dependency of the module */
            catch (LinkageError e) {
                problems.add(Problem.ofFlow("a library that it needs isn't there: " + InvalidFlow.firstLine(e)).ofConnection(name));
            }
        }
        var all = new OpenConnections(given);
        if (problems.isEmpty())
            return all;
        var refusal = new InvalidFlow(problems);
        try {
            all.close();
        }
        catch (Exception e) {
            refusal.addSuppressed(e);
        }
        throw refusal;
    }

    private static <R> Resource<R> open(FlowModule<R> module, FlowDefinition.Connection connection, SecretResolver secrets) throws Exception
    {
        return new Resource<>(module, Optional.empty(), open(module.connection().orElseThrow(), connection, secrets));
    }

    private static <R, C extends Record> R open(ConnectionType<R, C> type, FlowDefinition.Connection connection, SecretResolver secrets) throws Exception
    {
        return switch (Settings.read(type.settings(), connection.config())) {
            case Settings.Read<C>(var settings) -> type.opening().open(settings, secrets);
            case Settings.Refused<C>(var problems) -> throw new InvalidFlow(problems);
        };
    }

    private static <R> Resource<R> named(String name, Resource<R> given)
    {
        return new Resource<>(given.module(), Optional.of(name), given.value());
    }

    /** All that {@link Checked#build} needs, with what the application gives itself. */
    public Resource<?>[] and(Resource<?>... others)
    {
        return Stream.concat(this.given.stream(), Stream.of(others)).toArray(Resource<?>[]::new);
    }

    /** Each of them, even if one fails to. */
    @Override
    public void close() throws Exception
    {
        List<Exception> failures = new ArrayList<>();
        /* A flow and those it uses can share some */
        Set<Object> closed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var one : this.given)
        {
            try {
                if (one.value() instanceof AutoCloseable open && closed.add(open))
                    open.close();
            }
            catch (Exception e) {
                failures.add(new IllegalStateException("the connection " + one.connection().orElseThrow() + " can't be closed: " + InvalidFlow.firstLine(e), e));
            }
        }
        if (failures.isEmpty())
            return;
        var first = failures.removeFirst();
        failures.forEach(first::addSuppressed);
        throw first;
    }
}
