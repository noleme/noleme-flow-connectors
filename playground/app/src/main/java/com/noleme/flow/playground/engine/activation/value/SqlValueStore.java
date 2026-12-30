package com.noleme.flow.playground.engine.activation.value;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.storage.Database;
import tools.jackson.databind.JsonNode;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Beside the runs, in the same database: a row for each value.
 */
public final class SqlValueStore implements ValueStore
{
    private final Database database;
    private final Room room;

    public SqlValueStore(Database database, Room room)
    {
        this.database = database;
        this.room = room;
    }

    @Override
    public Room room()
    {
        return this.room;
    }

    @Override
    public void keep(String activation, Map<String, JsonNode> values)
    {
        values.forEach((name, value) -> this.database.update("insert into kept_values (activation, name, content) values (?, ?, ?) on conflict (activation, name) do update set content = excluded.content", activation, name, value.toString()));
    }

    @Override
    public Map<String, JsonNode> find(String activation)
    {
        return this.database.query("select name, content from kept_values where activation = ?", row -> new Named(row.getString("name"), Formats.JSON.readTree(row.getString("content"))), activation)
            .stream()
            .collect(Collectors.toMap(Named::name, Named::value))
        ;
    }

    @Override
    public void forget(Collection<String> activations)
    {
        if (!activations.isEmpty())
            this.database.update("delete from kept_values where activation in (" + String.join(", ", Collections.nCopies(activations.size(), "?")) + ")", activations.toArray());
    }

    private record Named(String name, JsonNode value) {}
}
