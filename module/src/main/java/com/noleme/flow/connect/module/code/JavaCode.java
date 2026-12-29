package com.noleme.flow.connect.module.code;

import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;

import java.util.List;

/**
 * A flow as Java, for who would rather go on from there.
 */
public sealed interface JavaCode
{
    /**
     * @param className that of the only public class in it, which its file has to be named after
     */
    record Written(String className, String text) implements JavaCode {}

    /**
     * @param problems what is wrong with the flow, or what can't be written yet, by step
     */
    record Refused(List<Problem> problems) implements JavaCode {}
}
