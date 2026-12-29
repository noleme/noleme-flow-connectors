package com.noleme.flow.connect.tablesaw.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.tablesaw.FlowTablesaw;
import com.noleme.flow.connect.tablesaw.TableProperties;
import tech.tablesaw.api.Table;

import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads a CSV as a table. Fails if a column is missing.
 */
public record TablesawReadCsv(
    @JsonPropertyDescription("The columns to read, with their types. If empty, all columns are read as text") Optional<List<TablesawColumn>> columns,
    @JsonPropertyDescription("The character between two values") @JsonProperty(defaultValue = ",") char separator,
    @JsonPropertyDescription("The first line has the column names") @JsonProperty(defaultValue = "true") boolean header,
    @JsonProperty(defaultValue = "UTF-8") String charset
) implements Transformer<InputStream, Table>
{
    public TablesawReadCsv
    {
        columns = columns.map(List::copyOf);
        properties(columns, separator, header, charset);
    }

    @Override
    public Table transform(InputStream content) throws Exception
    {
        var properties = properties(this.columns, this.separator, this.header, this.charset);
        var read = this.columns.isPresent() || !this.header
            ? FlowTablesaw.readCsv(properties)
            : FlowTablesaw.readCsv(Map.of(), csv -> csv.separator(this.separator))
        ;
        return read.transform(content);
    }

    /** They refuse what can't be. */
    private static TableProperties properties(Optional<List<TablesawColumn>> columns, char separator, boolean header, String charset)
    {
        return new TableProperties(
            Optional.empty(),
            Optional.of(Charset.forName(charset)),
            Optional.of(separator),
            Optional.empty(),
            Optional.empty(),
            Optional.of(header),
            Optional.empty(),
            columns.orElse(List.of()).stream().map(TablesawColumn::properties).toList()
        );
    }
}
