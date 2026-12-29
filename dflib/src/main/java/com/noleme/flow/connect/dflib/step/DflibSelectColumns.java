package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import org.dflib.DataFrame;
import org.dflib.Exp;

/**
 * Keeps some columns, or computes new ones.
 */
public record DflibSelectColumns(
    @JsonPropertyDescription("The columns to keep or create, as in `customer, long(amount) / 100 as euros`" + Expressions.TYPED) String columns
) implements Transformer<DataFrame, DataFrame>
{
    public DflibSelectColumns
    {
        Expressions.parsed(() -> Exp.parseExps(columns));
    }

    @Override
    public DataFrame transform(DataFrame table)
    {
        return table.cols().select(this.columns).materialize();
    }
}
