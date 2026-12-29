package com.noleme.flow.playground.engine.access;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Gives a role in the application to those who sign in.
 *
 * @param givenBy what gives each role: roles or groups of the identity provider, emails, or {@code *} for everyone
 */
public record RoleMapping(Map<Role, List<String>> givenBy)
{
    private static final String EVERYONE = "*";

    public RoleMapping
    {
        givenBy = Map.copyOf(givenBy);
    }

    /**
     * The highest one.
     *
     * @param roles those that the provider tells
     * @param email only if the provider checked that it's theirs: anyone could write another one
     */
    public Optional<Role> roleOf(Collection<String> roles, Optional<String> email)
    {
        return Stream.of(Role.values())
            .filter(role -> gives(this.givenBy.getOrDefault(role, List.of()), roles, email))
            .max(Comparator.naturalOrder());
    }

    private static boolean gives(List<String> wanted, Collection<String> roles, Optional<String> email)
    {
        return wanted.stream().anyMatch(one -> one.equals(EVERYONE) || (one.contains("@") ? email.filter(one::equalsIgnoreCase).isPresent() : roles.contains(one)));
    }
}
