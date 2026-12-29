package com.noleme.flow.playground.engine.setting;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;

import java.util.Optional;

/**
 * What the admins of the application change in the page, for all workspaces. A setting that no one changed isn't there: the configuration tells it.
 */
@Singleton
public class AppSettingStore
{
    private final Database database;

    AppSettingStore(Database database)
    {
        this.database = database;
    }

    /** @param type what it was set as */
    public <T> Optional<T> find(String name, Class<T> type)
    {
        return this.database.query("select value from app_settings where name = ?", row -> Formats.JSON.readValue(row.getString("value"), type), name).stream().findFirst();
    }

    /** In place of the one that is there. */
    public void set(String name, Object value)
    {
        this.database.update("insert into app_settings (name, value) values (?, ?) on conflict (name) do update set value = excluded.value", name, Formats.JSON.writeValueAsString(value));
    }
}
