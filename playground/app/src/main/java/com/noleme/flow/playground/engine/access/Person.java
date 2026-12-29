package com.noleme.flow.playground.engine.access;

import java.util.Objects;
import java.util.Optional;

/**
 * Who uses the application, as their identity provider tells them.
 *
 * @param issuer the provider
 * @param subject what it calls them, which never changes
 * @param name what they are called. Some providers leave it out of what an agent brings
 * @param role the one that they have in the application: an admin is one in every workspace, a user is one in the default workspace
 */
public record Person(String issuer, String subject, Optional<String> name, Optional<String> email, Optional<Role> role)
{
    /** Without a login, nobody is told from anybody else. */
    public static final Person ANYONE = new Person("", "", Optional.empty(), Optional.empty(), Optional.of(Role.ADMIN));

    public Person
    {
        Objects.requireNonNull(issuer, "issuer cannot be null");
        Objects.requireNonNull(subject, "subject cannot be null");
    }

    /** Their name, or what is known of them. */
    public String shownAs()
    {
        return this.name.or(this::email).orElse(this.subject);
    }

    /** Whatever changed about them meanwhile. */
    public boolean is(Person other)
    {
        return this.issuer.equals(other.issuer) && this.subject.equals(other.subject);
    }
}
