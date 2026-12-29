package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.dflib.FlowDataFrame;
import org.dflib.DataFrame;
import org.dflib.csv.Csv;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * Reads a CSV with a header, in UTF-8, as a table.
 */
public record DflibReadCsv(
    @JsonPropertyDescription("The type of each column that isn't text") Optional<List<DflibColumn>> columns,
    @JsonPropertyDescription("The character between two values") @JsonProperty(defaultValue = ",") char separator
) implements Transformer<InputStream, DataFrame>
{
    public DflibReadCsv
    {
        columns = columns.map(List::copyOf);
    }

    @Override
    public DataFrame transform(InputStream content) throws Exception
    {
        var csv = Csv.loader();
        this.columns.orElse(List.of()).forEach(column -> column.in(csv));
        return FlowDataFrame.readCsv(csv, this.separator).transform(content);
    }
}
