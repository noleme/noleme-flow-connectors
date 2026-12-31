package com.noleme.flow.playground.engine.endpoint;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Format;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Verb;
import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;
import tools.jackson.core.type.TypeReference;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The flows that programs can call: at most one endpoint for each.
 */
@Singleton
public class EndpointStore
{
    private final Database database;

    EndpointStore(Database database)
    {
        this.database = database;
    }

    public List<Endpoint> all()
    {
        return this.database.query("select * from endpoints", EndpointStore::endpoint);
    }

    public Optional<Endpoint> find(String flow)
    {
        return this.database.query("select * from endpoints where flow = ?", EndpointStore::endpoint, flow).stream().findFirst();
    }

    /** In place of the one that the flow has. */
    public void set(Endpoint endpoint)
    {
        this.database.update("""
            insert into endpoints (flow, verb, result, format, asked, inputs, cache_seconds, is_on, since) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict (flow) do update set verb = excluded.verb, result = excluded.result, format = excluded.format, asked = excluded.asked, inputs = excluded.inputs, cache_seconds = excluded.cache_seconds, is_on = excluded.is_on, since = excluded.since
            """, endpoint.flow(), endpoint.verb().name(), endpoint.result(), endpoint.format().name(), Formats.JSON.writeValueAsString(endpoint.asked()), Formats.JSON.writeValueAsString(endpoint.inputs()), endpoint.cacheSeconds().orElse(null), endpoint.isOn() ? 1L : 0L, endpoint.since().toEpochMilli());
    }

    public void remove(String flow)
    {
        this.database.update("delete from endpoints where flow = ?", flow);
    }

    private static Endpoint endpoint(ResultSet row) throws SQLException
    {
        return new Endpoint(
            row.getString("flow"),
            Verb.valueOf(row.getString("verb")),
            row.getString("result"),
            Format.valueOf(row.getString("format")),
            Formats.JSON.readValue(row.getString("asked"), new TypeReference<>() {}),
            Formats.JSON.readValue(row.getString("inputs"), new TypeReference<>() {}),
            /* A driver gives an Integer, and the other a Long */
            Optional.ofNullable((Number) row.getObject("cache_seconds")).map(Number::intValue),
            row.getLong("is_on") == 1,
            Instant.ofEpochMilli(row.getLong("since"))
        );
    }
}
