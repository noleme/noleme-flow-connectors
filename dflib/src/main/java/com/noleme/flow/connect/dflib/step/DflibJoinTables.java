package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import org.dflib.DataFrame;
import org.dflib.JoinType;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Joins two tables on the columns that have the same values, or side by side, row by row.
 */
public record DflibJoinTables(
    @JsonPropertyDescription("The columns to match, present in both tables. Not used by `ZIP`") Optional<List<String>> on,
    @JsonPropertyDescription("How rows are matched. `LEFT` also keeps unmatched rows of the first table, `RIGHT` those of the other one, and `FULL` both. `ZIP` pairs rows by position, for example with an API's answer to a list") @JsonProperty(defaultValue = "INNER") How how
) implements BiTransformer<DataFrame, DataFrame, DataFrame> {
    public DflibJoinTables
    {
        on = on.map(List::copyOf);
        if (how == How.ZIP && on.isPresent())
            throw new IllegalArgumentException("ZIP compares nothing: on is for the others");
        if (how != How.ZIP && on.stream().allMatch(List::isEmpty))
            throw new IllegalArgumentException("on which columns?");
    }

    @Override
    public DataFrame transform(DataFrame table, DataFrame other) throws Exception
    {
        return this.how == How.ZIP
            ? zipped(table, other)
            : FlowDataFrame.join(JoinType.valueOf(this.how.name().toLowerCase(Locale.ROOT)), this.on.orElseThrow().toArray(String[]::new)).transform(table, other)
        ;
    }

    private static DataFrame zipped(DataFrame table, DataFrame other)
    {
        if (table.height() != other.height())
            throw new IllegalArgumentException("there are " + table.height() + " rows, and " + other.height() + " in the other table: which one goes with which?");
        return table.innerJoin(other).positional().select().materialize();
    }

    public enum How { INNER, LEFT, RIGHT, FULL, ZIP }
}
