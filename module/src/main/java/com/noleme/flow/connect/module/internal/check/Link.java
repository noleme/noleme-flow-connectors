package com.noleme.flow.connect.module.internal.check;

import com.noleme.flow.connect.module.type.NodeType.Port;

/** What an input takes. */
public record Link(String step, Port output)
{
    /** @param in a step, or one of its outputs, as in {@code opened.content} */
    public static String stepOf(String in)
    {
        int dot = in.indexOf('.');
        return dot < 0 ? in : in.substring(0, dot);
    }
}
