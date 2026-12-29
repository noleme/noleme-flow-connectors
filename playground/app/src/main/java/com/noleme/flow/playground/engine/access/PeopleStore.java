package com.noleme.flow.playground.engine.access;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.storage.Conditions;
import com.noleme.flow.playground.storage.Database;
import jakarta.inject.Singleton;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Those who signed in, and the roles that each was given, in the application and in workspaces.
 */
@Singleton
public class PeopleStore
{
    private final Database database;

    private static final String IN = "select p.id, p.name, p.email, m.role from people p left join members m on m.person = p.id and m.workspace = ?";
    private static final String IN_ORDER = " order by lower(p.name), p.id";

    private record Membership(String person, String workspace, Role role) {}

    PeopleStore(Database database)
    {
        this.database = database;
    }

    /** They are there, with the name and the email that they have now, if they are told. Gives their id. */
    public String keep(Person person)
    {
        long now = System.currentTimeMillis();
        this.database.update(
            """
                insert into people (id, issuer, subject, name, email, role, first_seen, last_seen) values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (issuer, subject) do update set
                    name = coalesce(?, people.name), email = coalesce(excluded.email, people.email), role = excluded.role, last_seen = excluded.last_seen
                """,
            UUID.randomUUID().toString(), person.issuer(), person.subject(), person.shownAs(), person.email().orElse(null), person.role().map(Role::name).orElse(null), now, now, person.name().orElse(null)
        );
        return this.database.query("select id from people where issuer = ? and subject = ?", row -> row.getString("id"), person.issuer(), person.subject()).getFirst();
    }

    /** All of them, by name. */
    public List<User> users(String asker)
    {
        var memberOf = this.database.query("select person, workspace, role from members", row -> new Membership(row.getString("person"), row.getString("workspace"), role(row, "role").orElseThrow())).stream()
            .collect(Collectors.groupingBy(Membership::person, Collectors.toMap(Membership::workspace, Membership::role)));
        return this.database.query("select p.*, a.name as given_by_name from people p left join people a on a.id = p.given_by" + IN_ORDER, row -> new User(
            row.getString("id"),
            row.getString("name"),
            Optional.ofNullable(row.getString("email")),
            role(row, "role"),
            given(row),
            memberOf.getOrDefault(row.getString("id"), Map.of()),
            Instant.ofEpochMilli(row.getLong("first_seen")),
            Instant.ofEpochMilli(row.getLong("last_seen")),
            row.getString("id").equals(asker)
        ));
    }

    /** The role that an admin gave them in the application. */
    public Optional<Role> givenTo(String person)
    {
        return this.database.query("select given_role from people where id = ?", row -> role(row, "given_role"), person).stream().flatMap(Optional::stream).findFirst();
    }

    /**
     * In place of the one that they were given before. False if there is no such person.
     *
     * @param by the id of who gives it
     */
    public boolean give(String person, Optional<Role> role, String by)
    {
        return this.database.update("update people set given_role = ?, given_by = ?, given_at = ? where id = ?", role.map(Role::name).orElse(null), by, System.currentTimeMillis(), person) == 1;
    }

    /** Empty as long as they chose nothing. */
    public Optional<Preferences> preferencesOf(String person)
    {
        return this.database.query("select preferences from people where id = ?", row -> Optional.ofNullable(row.getString("preferences")), person).stream().flatMap(Optional::stream).findFirst()
            .map(told -> Formats.JSON.readValue(told, Preferences.class));
    }

    /** In place of those that they had. */
    public void prefer(String person, Preferences preferences)
    {
        this.database.update("update people set preferences = ? where id = ?", Formats.JSON.writeValueAsString(preferences), person);
    }

    /** By the id of the workspace. */
    public Map<String, Role> rolesOf(String person)
    {
        return this.database.query("select workspace, role from members where person = ?", row -> Map.entry(row.getString("workspace"), role(row, "role").orElseThrow()), person).stream()
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public List<Member> members(String workspace)
    {
        return this.database.query(IN + " where m.role is not null" + IN_ORDER, PeopleStore::member, workspace);
    }

    public List<Member> find(String workspace, String like, int most)
    {
        var part = Conditions.containing(like);
        return this.database.query(IN + " where lower(p.name) like ? escape '!' or lower(p.email) like ? escape '!'" + IN_ORDER + " limit ?", PeopleStore::member, workspace, part, part, most);
    }

    /** False if there is no such person. */
    public boolean join(String workspace, String person, Role role)
    {
        return this.database.update("insert into members (workspace, person, role) select ?, id, ? from people where id = ? on conflict (workspace, person) do update set role = excluded.role", workspace, role.name(), person) == 1;
    }

    public void leave(String workspace, String person)
    {
        this.database.update("delete from members where workspace = ? and person = ?", workspace, person);
    }

    private static Member member(ResultSet row) throws SQLException
    {
        return new Member(row.getString("id"), row.getString("name"), Optional.ofNullable(row.getString("email")), role(row, "role"));
    }

    private static Optional<User.Given> given(ResultSet row) throws SQLException
    {
        var by = row.getString("given_by_name");
        var at = Instant.ofEpochMilli(row.getLong("given_at"));
        return role(row, "given_role").map(role -> new User.Given(role, by, at));
    }

    public static Optional<Role> role(ResultSet row, String column) throws SQLException
    {
        return Optional.ofNullable(row.getString(column)).map(Role::valueOf);
    }
}
