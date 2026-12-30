package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.settings.InputsOf;
import org.dflib.DataFrame;
import org.dflib.Sorter;

import java.util.Map;

/**
 * Sorts the rows of a table.
 */
public record DflibSortRows(
    @JsonPropertyDescription("The sort order, as in `long(total) desc, customer`") String by,
    @InputsOf("by") Map<String, Object> inputs
) implements Transformer<DataFrame, DataFrame> {
    public DflibSortRows(String by)
    {
        this(by, Map.of());
    }

    public DflibSortRows
    {
        by = Expressions.filled(by, inputs);
        Expressions.parsed(Sorter::parseSorters, by);
    }

    @Override
    public DataFrame transform(DataFrame table)
    {
        return table.sort(this.by).materialize();
    }
}
