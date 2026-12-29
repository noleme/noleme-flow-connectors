package com.noleme.flow.connect.dflib.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.module.item.Items;
import org.dflib.DataFrame;
import tools.jackson.databind.JsonNode;

import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Reads a JSON list as a table, with a column for each field.
 */
public record DflibReadJson(
    @JsonPropertyDescription("The path to the rows, as in `data.stations`. It can lead to a list, or to an object that becomes one row. If the JSON is itself a list, the path applies to each item. By default, the whole JSON is used") Optional<String> at
) implements Transformer<InputStream, DataFrame>
{
    @Override
    public DataFrame transform(InputStream content) throws Exception
    {
        return new DflibToTable<>().transform(this.rows(Items.EXACT.readTree(content)));
    }

    List<JsonNode> rows(JsonNode json)
    {
        if (this.at.isPresent())
            return (json.isArray() ? json.valueStream() : Stream.of(json)).flatMap(item -> rowsAt(item, this.at.get())).toList();
        if (json.isArray())
            return json.valueStream().toList();
        throw new IllegalArgumentException("the JSON isn't a list of rows" + (json.isObject() ? ", with the fields " + String.join(", ", json.propertyNames()) : ""));
    }

    /** Some APIs answer with one item, rather than a list, when there is only one. */
    private static Stream<JsonNode> rowsAt(JsonNode item, String path)
    {
        var rows = Items.field(item, path).orElseThrow(() -> new IllegalArgumentException("the JSON has nothing at " + path));
        return rows.isArray() ? rows.valueStream() : Stream.of(rows);
    }
}
