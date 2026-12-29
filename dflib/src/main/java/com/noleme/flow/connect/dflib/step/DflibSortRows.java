package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import org.dflib.DataFrame;
import org.dflib.Sorter;

/**
 * Sorts the rows of a table.
 */
public record DflibSortRows(
    @JsonPropertyDescription("The sort order, as in `long(total) desc, customer`") String by
) implements Transformer<DataFrame, DataFrame>
{
    public DflibSortRows
    {
        Expressions.parsed(() -> Sorter.parseSorters(by));
    }

    @Override
    public DataFrame transform(DataFrame table)
    {
        return table.sort(this.by).materialize();
    }
}
