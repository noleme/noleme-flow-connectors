package com.noleme.flow.connect.module.internal.check;

import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.internal.check.Catalogue.Declared;
import com.noleme.flow.connect.module.internal.step.Arguments;
import com.noleme.flow.connect.module.type.WrapperType;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** All that a step needs to be made, apart from a resource. */
public sealed interface ReadyStep
{
    List<Link> links();

    /**
     * One whose type a module declares.
     *
     * @param step as it is written
     * @param settings what its {@code config} says
     * @param connection the name of the one that it uses
     */
    record OfModule<R, C extends Record>(
        FlowDefinition.Step step,
        Declared<R, C> declared,
        C settings,
        List<Link> links,
        Optional<String> connection,
        List<Wrapping> wrappings
    ) implements ReadyStep {}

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
