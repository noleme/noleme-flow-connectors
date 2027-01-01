package com.noleme.flow.connect.module.internal.check;

import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.internal.check.Catalogue.Declared;
import com.noleme.flow.connect.module.internal.step.Arguments;
import com.noleme.flow.connect.module.type.WrapperType;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** All that a step needs to be made, apart from a resource. */
public sealed interface ReadyStep
{
    /** What its inputs take. */
    List<Link> links();

    /** All that has to be made before it. */
    List<Link> needs();

    /**
     * One whose type a module declares.
     *
     * @param step as it is written
     * @param settings what its {@code config} says
     * @param connection the name of the one that it uses
     * @param conditions what tells whether its error branches take a failure, by the names of those that depend on something
     */
    record OfModule<R, C extends Record>(
        FlowDefinition.Step step,
        Declared<R, C> declared,
        C settings,
        List<Link> links,
        Optional<String> connection,
        List<Wrapping> wrappings,
        Map<String, Link> conditions
    ) implements ReadyStep {
        @Override
        public List<Link> needs()
        {
            return Stream.concat(this.links.stream(), this.conditions.values().stream()).toList();
        }
    }

    /**
     * One that is another flow.
     *
     * @param linked what its inputs take, by key
     * @param given the values of the others, from the settings of the step or by default
     */
    record OfFlow(String type, CheckedFlow flow, Map<String, Link> linked, Map<String, Object> given) implements ReadyStep
    {
        @Override
        public List<Link> links()
        {
            return List.copyOf(this.linked.values());
        }

        @Override
        public List<Link> needs()
        {
            return this.links();
        }
    }

    /**
     * What a step is called through.
     *
     * @param name such as {@code resilience.retry}
     */
    record Wrapping(String name, WrapperType type, Arguments settings)
    {
        public Wrapper make()
        {
            return (Wrapper) this.type.made().make(null, this.settings);
        }
    }
}
