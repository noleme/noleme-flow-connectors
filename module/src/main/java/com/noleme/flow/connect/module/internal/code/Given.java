package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.internal.code.JavaTypes.Written;

import java.util.Map;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * What a step gives to those after it.
 *
 * @param outputs by name. There is none for a step that only ends a branch
 */
record Given(Chain chain, SequencedMap<String, Output> outputs)
{
    static Given value(Chain chain, Written type)
    {
        return new Given(chain, new TreeMap<>(Map.of("value", new Output(type, ""))));
    }

    /** See {@link Chain#with}. */
    Given with(String more)
    {
        return new Given(this.chain.with(more), this.outputs);
    }

    /** The same, once a variable has it. */
    Given in(String variable)
    {
        return new Given(Chain.of(variable), this.outputs);
    }

    /** What gets a node of it: any does, for a run to find the others. */
    String access()
    {
        return this.outputs.isEmpty() ? "" : this.outputs.firstEntry().getValue().access();
    }

    /**
     * @param type that of its values
     * @param access what comes after the chain to have it, such as {@code .content()}. Empty if the chain is the output itself
     */
    record Output(Written type, String access) {}
}
