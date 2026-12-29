package com.noleme.flow.playground.engine.access;

import com.noleme.flow.playground.engine.workspace.Workspace;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What someone may do, and where.
 *
 * @param isAdmin whether they are an admin of the application, who also makes the workspaces and gives others their roles
 * @param mayChat whether the assistant is for them, which the account of the server pays for. The demo isn't enough: everyone has it
 * @param everywhere the role that they have in all workspaces, if any
 * @param roles in each workspace otherwise, by its id
 */
public record Grants(boolean isAdmin, boolean mayChat, Optional<Role> everywhere, Map<String, Role> roles)
{
    public static final Grants NONE = new Grants(false, false, Optional.empty(), Map.of());

    public Grants
    {
        roles = Map.copyOf(roles);
    }

    /**
     * @param role the one that they have in the application
     * @param memberOf those that they were given in workspaces
     * @param demos the workspaces where everyone may run what is there
     */
    public static Grants of(Optional<Role> role, Map<String, Role> memberOf, Collection<String> demos)
    {
        if (role.equals(Optional.of(Role.ADMIN)))
            return new Grants(true, true, role, Map.of());
        var roles = new HashMap<>(memberOf);
        role.ifPresent(one -> roles.merge(Workspace.DEFAULT, one, Role::atLeast));
        demos.forEach(demo -> roles.merge(demo, Role.OPERATOR, Role::atLeast));
        var given = Stream.concat(role.stream(), memberOf.values().stream());
        return new Grants(false, given.anyMatch(one -> one.compareTo(Role.VIEWER) >= 0), Optional.empty(), roles);
    }

    public Optional<Role> roleIn(String workspace)
    {
        return this.everywhere.or(() -> Optional.ofNullable(this.roles.get(workspace)));
    }

    /** Whether a workspace is there for them: a caller isn't told of it. */
    public boolean maySee(String workspace)
    {
        return this.roleIn(workspace).filter(role -> role.compareTo(Role.VIEWER) >= 0).isPresent();
    }

    /** Whether they may do anything at all. */
    public boolean isAny()
    {
        return this.everywhere.isPresent() || !this.roles.isEmpty();
    }

    /**
     * A part of them, for something that acts for this person. It's never an admin of the application, and has no assistant.
     *
     * @param most the highest role that it has anywhere
     * @param workspace the only one that it's for, if it isn't for all
     */
    public Grants within(Role most, Optional<String> workspace)
    {
        return workspace
            .map(one -> new Grants(false, false, Optional.empty(), this.roleIn(one).map(role -> Map.of(one, role.atMost(most))).orElse(Map.of())))
            .orElseGet(() -> new Grants(
                false,
                false,
                this.everywhere.map(most::atMost),
                this.roles.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, role -> role.getValue().atMost(most)))
            ));
    }
}
