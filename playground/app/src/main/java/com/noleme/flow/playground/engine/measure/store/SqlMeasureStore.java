package com.noleme.flow.playground.engine.measure.store;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.measure.Measures;
import com.noleme.flow.playground.storage.Database;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Beside the flows and their runs, in the same database: a row of JSON for each run.
 */
public final class SqlMeasureStore implements MeasureStore
{
    private final Database database;

    public SqlMeasureStore(Database database)
    {
        this.database = database;
    }

    @Override
    public void keep(Measures measures)
    {
        this.database.update("""
            insert into measures (activation, flow, at, content) values (?, ?, ?, ?)
            on conflict (activation) do update set content = excluded.content
            """, measures.activation(), measures.flow(), measures.at().toEpochMilli(), Formats.JSON.writeValueAsString(measures));
    }

    @Override
    public Optional<Measures> find(String activation)
    {
        return this.database.query("select content from measures where activation = ?", SqlMeasureStore::measures, activation).stream().findFirst();
    }

    @Override
    public List<Measures> latest(String flow, int most)
    {
        return this.database.query("select content from measures where flow = ? order by at desc limit ?", SqlMeasureStore::measures, flow, most);
    }

    @Override
    public int forget(Instant before, int most)
    {
        return this.database.update("""
            delete from measures
            where at < ? or activation in (
                select ranked.activation from (select activation, row_number() over (partition by flow order by at desc) as place from measures) ranked
                where ranked.place > ? and not exists (select 1 from activations a where a.id = ranked.activation)
            )
            """, before.toEpochMilli(), most);
    }

    private static Measures measures(ResultSet row) throws SQLException
    {
        return Formats.JSON.readValue(row.getString("content"), Measures.class);
    }
}
