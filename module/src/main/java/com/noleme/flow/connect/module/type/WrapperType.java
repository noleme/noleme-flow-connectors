package com.noleme.flow.connect.module.type;

import com.noleme.flow.Wrapper;
import com.noleme.flow.connect.module.internal.step.MadeClass;

/**
 * A way of calling a step on the flow's behalf, such as again after a failure. A step says those it wants in its {@code with},
 * whatever their module and its own.
 *
 * @param description what it does, in words, for who picks it in a UI
 * @param made the class that it is
 */
public record WrapperType(String name, String description, MadeClass made)
{
    /**
     * One that is a public class, whose settings are what its constructor takes, as for {@link NodeType#of}. Each step has its own: what it
     * counts is about that step, in the flow of one build.
     *
     * @throws IllegalArgumentException if the class can't be made from settings
     */
    public static WrapperType of(String name, String description, Class<? extends Wrapper> wrapper)
    {
        return new WrapperType(name, description, MadeClass.of(wrapper));
    }
}
