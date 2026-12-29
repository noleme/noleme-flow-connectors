package com.noleme.flow.connect.module.item;

import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * What is in a table, whichever library it is of.
 *
 * @param first gives as many as it is asked for, from the first one, each with its values by column
 */
public record Rows(int howMany, IntFunction<List<Map<String, Object>>> first)
{
    public List<Map<String, Object>> all()
    {
        return this.first.apply(this.howMany);
    }
}
