package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.settings.InputsOf;
import org.dflib.Condition;
import org.dflib.DataFrame;
import org.dflib.Exp;

import java.util.Map;

/**
 * Keeps the rows that match a condition.
 */
public record DflibFilterRows(
    @JsonPropertyDescription("The rows to keep, as in `long(amount) > 1000 and customer = 'ada'`" + Expressions.TYPED) String condition,
    @InputsOf("condition") Map<String, Object> inputs
) implements Transformer<DataFrame, DataFrame>
{
    public DflibFilterRows(String condition)
    {
        this(condition, Map.of());
    }

    public DflibFilterRows
    {
        condition = Expressions.filled(condition, inputs);
        if (!(Expressions.parsed(Exp::parseExp, condition) instanceof Condition))
            throw new IllegalArgumentException(condition + " isn't a condition, which is true or false");
    }

    @Override
    public DataFrame transform(DataFrame table)
    {
        return table.rows(this.condition).select().materialize();
    }
}
