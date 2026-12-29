package com.noleme.flow.connect.module.internal.build;


import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.FlowModule.Resource;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.internal.check.Catalogue;
import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.ReadyStep;
import com.noleme.flow.connect.module.internal.core.CoreModule;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.settings.None;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the steps of a flow find what they need in.
 *
 * @param scope what comes before the names of its connections: nothing, unless it is used in another
 */
public record Resources(Map<Use, Object> all, String scope)
{
    private static final Logger logger = LoggerFactory.getLogger(Resources.class);
    private static final Watcher LOGGED = (step, letter) -> logger.warn("The step {} failed, and the run goes on without what it would have given", step, letter.cause());

    /** What a resource is for: a connection, or else all the steps of a module that have none. */
    public record Use(String module, Optional<String> connection) {}

    /**
     * @throws IllegalArgumentException if something is given to a module that isn't there, or twice
     */
    public static Resources of(Catalogue catalogue, Resource<?>... given)
    {
        Map<Use, Object> all = new HashMap<>();
        for (FlowModule<?> module : catalogue.modules().values())
        {
            if (module.needs() == None.class)
                all.put(new Use(module.name().inFiles(), Optional.empty()), new None());
        }
        for (Resource<?> one : given)
        {
            var name = one.module().name().inFiles();
            if (!one.module().equals(catalogue.modules().get(name)))
                throw new IllegalArgumentException("the module " + name + " isn't one of these types");
            if (all.put(new Use(name, one.connection()), one.value()) != null)
                throw new IllegalArgumentException("the module " + name + " is given two resources" + one.connection().map(" for the connection "::concat).orElse(""));
        }
        all.putIfAbsent(new Use(CoreModule.FLOW.name().inFiles(), Optional.empty()), LOGGED);
        return new Resources(all, "");
    }

    /** Those of a flow that is a step of this one. */
    Resources within(String step)
    {
        return new Resources(this.all, this.scope + step + "/");
    }

    Watcher watcher()
    {
        return this.of(CoreModule.FLOW, Optional.empty());
    }

    /** That of its connection, or of its whole module. */
    public <R> R of(ReadyStep.OfModule<R, ?> step)
    {
        return this.of(step.declared().module(), step.connection());
    }

    private <R> R of(FlowModule<R> module, Optional<String> connection)
    {
        var found = this.all.get(new Use(module.name().inFiles(), connection.map(this.scope::concat)));
        return module.needs().cast(found != null ? found : this.all.get(new Use(module.name().inFiles(), Optional.empty())));
    }

    /** The steps that aren't given what their module needs. */
    List<Problem> missingFor(CheckedFlow flow)
    {
        List<Problem> missing = new ArrayList<>();
        flow.steps().forEach((name, step) -> {
            switch (step) {
                case ReadyStep.OfModule<?, ?> one -> {
                    var module = one.declared().module();
                    if (one.declared().needsResource() && this.of(one) == null)
                        missing.add(Problem.of(name, module.connection().isPresent() && one.connection().isEmpty()
                            ? "needs a connection of the type " + module.name().inFiles() + ", and there is none"
                            : "the module " + module.name().inFiles() + " isn't given its " + module.needs().getSimpleName() + one.connection().map(" for the connection "::concat).orElse("")));
                }
                case ReadyStep.OfFlow used -> this.within(name).missingFor(used.flow()).forEach(problem -> missing.add(problem.inFlowOf(name)));
            }
        });
        return missing;
    }
}
