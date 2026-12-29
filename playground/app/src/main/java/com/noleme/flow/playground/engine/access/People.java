package com.noleme.flow.playground.engine.access;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.workspace.WorkspaceStore;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Those who signed in, and what each may do.
 */
public final class People
{
    private final PeopleStore store;
    private final WorkspaceStore workspaces;
    /* The id of each one. That someone is there is only written when they come back into it, rather than at each request */
    private final Cache<Person, String> known = Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(Duration.ofMinutes(5)).build();

    public People(PeopleStore store, WorkspaceStore workspaces)
    {
        this.store = store;
        this.workspaces = workspaces;
    }

    /** The id of someone who is there. From the first time on, others can give them a role. */
    public String idOf(Person person)
    {
        return this.known.get(person, this.store::keep);
    }

    /** What they may do from now on. */
    public Grants grantsOf(Person person)
    {
        return this.grantsOf(this.idOf(person), person.role());
    }

    /**
     * Of someone who may not be there.
     *
     * @param role the one that they had in the application when they last came
     */
    public Grants grantsOf(String id, Optional<Role> role)
    {
        var given = this.store.givenTo(id);
        return Grants.of(role.map(one -> given.map(one::atLeast).orElse(one)).or(() -> given), this.store.rolesOf(id), this.workspaces.demos());
    }

    /** Empty as long as they chose nothing. */
    public Optional<Preferences> preferencesOf(Person person)
    {
        return this.store.preferencesOf(this.idOf(person));
    }

    /** In place of those that they had. */
    public void prefer(Person person, Preferences preferences)
    {
        this.store.prefer(this.idOf(person), preferences);
    }

    /** All of them, by name. */
    public List<User> users(Person asker)
    {
        return this.store.users(this.idOf(asker));
    }

    /**
     * Gives someone a role in the application, or takes back the one that they were given here.
     *
     * @throws Absent if there is no such person
     * @throws Conflict if it's themselves: the last admin could lock everyone out
     */
    public void give(Person admin, String person, Optional<Role> role)
    {
        var by = this.idOf(admin);
        if (by.equals(person))
            throw new Conflict("You can't change your own role: ask another admin");
        if (!this.store.give(person, role, by))
            throw nobody();
    }

    /** Those of a workspace, by name. */
    public List<Member> members(String workspace)
    {
        return this.store.members(workspace);
    }

    /**
     * Whoever could become a member of a workspace, and the members too, by name.
     *
     * @param like a part of their name or of their email
     */
    public List<Member> find(String workspace, String like, int most)
    {
        return this.store.find(workspace, like, most);
    }

    /**
     * In place of the role that they have there, if any.
     *
     * @throws Absent if there is no such person
     */
    public void join(String workspace, String person, Role role)
    {
        if (!this.store.join(workspace, person, role))
            throw nobody();
    }

    /** Nothing happens if they aren't one. */
    public void leave(String workspace, String person)
    {
        this.store.leave(workspace, person);
    }

    private static Absent nobody()
    {
        return new Absent("There is nobody with this id");
    }
}
