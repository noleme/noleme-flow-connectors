package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.internal.check.CheckedFlow;
import com.noleme.flow.connect.module.internal.check.Link;
import com.noleme.flow.connect.module.internal.check.ReadyStep;
import com.noleme.flow.connect.module.internal.core.FlowInput;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Leaves out of a flow the steps whose class other code can't have, and those that need them.
 */
final class LeftOut
{
    private static final String CORE = "flow.";

    private LeftOut() {}

    /**
     * @param isOwn whether only this application has a class
     * @return the same flow without them. It still has all of its inputs
     */
    static CheckedFlow of(CheckedFlow flow, Predicate<Class<?>> isOwn)
    {
        var steps = new LinkedHashMap<String, ReadyStep>();
        /* Each comes after those that it follows */
        flow.steps().forEach((name, ready) -> {
            if (!ready.needs().stream().allMatch(link -> isGiven(steps.get(link.step()), link)))
                return;
            switch (ready) {
                case ReadyStep.OfModule<?, ?> step when classesOf(step).noneMatch(isOwn) -> steps.put(name, step);
                case ReadyStep.OfModule<?, ?> _ -> {}
                case ReadyStep.OfFlow used -> {
                    var inner = of(used.flow(), isOwn);
                    if (inner.equals(used.flow()) || !inner.steps().values().stream().allMatch(LeftOut::isInput))
                        steps.put(name, new ReadyStep.OfFlow(used.type(), inner, used.linked(), used.given()));
                }
            }
        });
        if (steps.equals(flow.steps()))
            return flow;
        /* Those of flow only make a value. Any other may also write something, so it stays even if nothing follows it anymore */
        List.copyOf(steps.sequencedKeySet().reversed()).stream()
            .filter(name -> steps.get(name) instanceof ReadyStep.OfModule<?, ?> step && step.step().type().startsWith(CORE))
            .filter(name -> follow(flow, name).findAny().isPresent() && follow(flow, name).noneMatch(steps::containsKey))
            .forEach(steps::remove);

        var results = new LinkedHashMap<>(flow.results());
        results.values().removeIf(result -> !steps.containsKey(result.step()));
        var flows = new LinkedHashMap<String, CheckedFlow>();
        flow.flows().keySet().forEach(name -> {
            if (steps.get(name) instanceof ReadyStep.OfFlow used)
                flows.put(name, used.flow());
        });
        var connections = new LinkedHashSet<>(flow.connections());
        connections.removeIf(name -> steps.values().stream().noneMatch(ready -> ready instanceof ReadyStep.OfModule<?, ?> step && step.connection().filter(name::equals).isPresent()));
        return new CheckedFlow(flow.definition(), steps, flow.inputs(), results, flow.taken(), flows, connections, flow.problems(), flow.awaited());
    }

    private static Stream<Class<?>> classesOf(ReadyStep.OfModule<?, ?> step)
    {
        return Stream.concat(step.declared().type().step().stream().map(one -> one.made()), step.wrappings().stream().map(one -> one.type().made()))
            .map(made -> made.constructor().getDeclaringClass())
        ;
    }

    private static boolean isGiven(ReadyStep from, Link link)
    {
        return switch (from) {
            case null -> false;
            case ReadyStep.OfFlow used -> used.flow().results().containsKey(link.output().name());
            case ReadyStep.OfModule<?, ?> _ -> true;
        };
    }

    static boolean isInput(ReadyStep ready)
    {
        return ready instanceof ReadyStep.OfModule<?, ?> step && step.settings() instanceof FlowInput;
    }

    private static Stream<String> follow(CheckedFlow flow, String name)
    {
        return flow.steps().entrySet().stream()
            .filter(one -> one.getValue().needs().stream().anyMatch(link -> link.step().equals(name)))
            .map(Map.Entry::getKey)
        ;
    }
}
