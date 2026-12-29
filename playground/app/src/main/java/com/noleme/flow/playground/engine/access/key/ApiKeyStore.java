package com.noleme.flow.playground.engine.access.key;

import com.noleme.flow.playground.engine.access.PeopleStore;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The API keys, by their hash.
 */
@Singleton
public class ApiKeyStore
{
    private final Database database;

    private static final String ALL = "select k.*, p.name as owner_name from api_keys k join people p on p.id = k.owner";
    private static final String LAST_FIRST = " order by k.made_at desc, k.id";
    /* The last use of a key is written that often, rather than at each request */
    private static final Duration USE_WRITTEN_EVERY = Duration.ofMinutes(1);

    /**
     * What a key that works tells.
     *
     * @param owner with the role that they had when they last came
     * @param isLongAgo whether its former use has to be written again
     */
    public record Used(String ownerId, Person owner, Role role, Optional<String> workspace, boolean isLongAgo) {}

    ApiKeyStore(Database database)
    {
        this.database = database;
    }

    public ApiKey create(String hash, String owner, String name, Role role, Optional<String> workspace, Duration lifetime)
    {
        var id = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        this.database.update(
            "insert into api_keys (id, hash, owner, name, role, workspace, made_at, expires_at) values (?, ?, ?, ?, ?, ?, ?, ?)",
            id, hash, owner, name, role.name(), workspace.orElse(null), now, now + lifetime.toMillis()
        );
        return this.database.query(ALL + " where k.id = ?", ApiKeyStore::key, id).getFirst();
    }

    /** The last one first. */
    public List<ApiKey> of(String owner)
    {
        return this.database.query(ALL + " where k.owner = ?" + LAST_FIRST, ApiKeyStore::key, owner);
    }

    /** The last one first. */
    public List<ApiKey> all()
    {
        return this.database.query(ALL + LAST_FIRST, ApiKeyStore::key);
    }

    /** False if there is none, or if it isn't that person's. */
    public boolean delete(String id, Optional<String> owner)
    {
        return owner
            .map(one -> this.database.update("delete from api_keys where id = ? and owner = ?", id, one))
            .orElseGet(() -> this.database.update("delete from api_keys where id = ?", id)) == 1;
    }

    /** Empty if there is no such key, or if it expired. */
    public Optional<Used> use(String hash)
    {
        long now = System.currentTimeMillis(), before = now - USE_WRITTEN_EVERY.toMillis();
        var found = this.database.query("select k.*, p.issuer, p.subject, p.name as owner_name, p.email, p.role as owner_role from api_keys k join people p on p.id = k.owner where k.hash = ? and k.expires_at > ?", row -> new Used(
            row.getString("owner"),
            new Person(row.getString("issuer"), row.getString("subject"), Optional.of(row.getString("owner_name")), Optional.ofNullable(row.getString("email")), PeopleStore.role(row, "owner_role")),
            Role.valueOf(row.getString("role")),
            Optional.ofNullable(row.getString("workspace")),
            /* Never is 0 */
            row.getLong("used_at") < before
        ), hash, now).stream().findFirst();
        if (found.filter(Used::isLongAgo).isPresent())
            this.database.update("update api_keys set used_at = ? where hash = ? and (used_at is null or used_at < ?)", now, hash, before);
        return found;
    }

    private static ApiKey key(ResultSet row) throws SQLException
    {
        return new ApiKey(
            row.getString("id"),
            row.getString("name"),
            row.getString("owner_name"),
            Role.valueOf(row.getString("role")),
            Optional.ofNullable(row.getString("workspace")),
            Instant.ofEpochMilli(row.getLong("made_at")),
            Instant.ofEpochMilli(row.getLong("expires_at")),
            Optional.of(row.getLong("used_at")).filter(at -> at > 0).map(Instant::ofEpochMilli)
        );
    }
}
