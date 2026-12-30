package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.settings.InputsOf;
import org.dflib.DataFrame;
import org.dflib.Exp;

import java.util.List;
import java.util.Map;

/**
 * Groups rows and computes values for each group, such as a total by customer.
 */
public record DflibGroupRows(
    @JsonPropertyDescription("The columns to group by. If empty, the result is a single row") List<String> by,
    @JsonPropertyDescription("The columns of the result, as in `customer, count() as orders, sum(long(amount)) as total`" + Expressions.TYPED + Expressions.NOTHING) String values,
    @InputsOf("values") Map<String, Object> inputs
) implements Transformer<DataFrame, DataFrame> {
    public DflibGroupRows(List<String> by, String values)
    {
        this(by, values, Map.of());
    }

    public DflibGroupRows
    {
        values = Expressions.filled(values, inputs);
        by = List.copyOf(by);
        Expressions.parsed(Exp::parseExps, values);
    }

    @Override
    public DataFrame transform(DataFrame table)
    {
        return grouped(table, this.by, this.values).materialize();
    }

    static DataFrame grouped(DataFrame table, List<String> by, String values)
    {
        return by.isEmpty() ? table.cols().agg(values) : table.group(by.toArray(String[]::new)).agg(values);
    }
}
