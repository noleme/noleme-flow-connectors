package com.noleme.flow.playground.api.access;

import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.access.Forbidden;
import com.noleme.flow.playground.engine.access.Grants;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What whoever sent the request may do. What answers it asks here first, whether it comes from the page or from an agent.
 */
@Singleton
public final class Access
{
    private final SecurityIdentity identity;
    private final Flows flows;
    private final boolean isLogin;

    /** The attributes of the identity, which {@link Gate} gives it. */
    static final String PERSON = "playground.person";
    static final String GRANTS = "playground.grants";
    /** Only there for an API key. */
    static final String IS_KEY = "playground.is-key";

    Access(SecurityIdentity identity, Flows flows, @ConfigProperty(name = "playground.login.enabled") boolean isLogin)
    {
        this.identity = identity;
        this.flows = flows;
        this.isLogin = isLogin;
    }

    public Person person()
    {
        return this.isLogin ? Objects.requireNonNull(this.identity.getAttribute(PERSON), "the gate lets nobody in without a person") : Person.ANYONE;
    }

    /**
     * @throws Forbidden for an API key, where it would get more than it has: the assistant of a chat may do all that its person may, and so may
     * another key
     */
    public Person signedIn()
    {
        if (this.identity.getAttribute(IS_KEY) != null)
            throw new Forbidden("This can't be done with an API key: sign in to the page");
        return this.person();
    }

    /** @throws Forbidden for whoever the assistant isn't for */
    public Person chatting()
    {
        var person = this.signedIn();
        if (!this.grants().mayChat())
            throw new Forbidden("The assistant is only for people who were given a role: ask an admin of the playground for one");
        return person;
    }

    /** @throws Absent without a login: what is about those who sign in isn't there */
    public Person user()
    {
        if (!this.isLogin)
            throw new Absent("The playground has no login");
        return this.signedIn();
    }

    public Grants grants()
    {
        if (!this.isLogin)
            return Grants.of(Person.ANYONE.role(), Map.of(), List.of());
        return Optional.ofNullable(this.identity.<Grants>getAttribute(GRANTS)).orElse(Grants.NONE);
    }

    /**
     * @param role the one that it takes
     * @throws Absent if they don't see this workspace. They aren't told whether there is one
     * @throws Forbidden if that takes more than they have there
     */
    public void check(Role role, String workspace)
    {
        var theirs = this.grants().roleIn(workspace).orElseThrow(() -> Absent.workspace(workspace));
        if (theirs.compareTo(role) < 0)
            throw new Forbidden(switch (theirs) {
                case CALLER -> "You can only call the APIs of the workspace " + workspace + ". To see what is in it, you need the role of viewer there";
                case VIEWER -> "You can only look at the workspace " + workspace + ". To run something in it, you need the role of operator there, and to change it, that of admin";
                case OPERATOR, ADMIN -> "You can run what is in the workspace " + workspace + ", but not change it: for that, you need the role of admin there";
            });
    }

    /**
     * @return a flow, if they have that role in its workspace
     * @throws Absent as {@link #check}, or if there is no such flow
     */
    public SavedFlow flow(Role role, String id)
    {
        var flow = this.flows.find(id).filter(one -> this.grants().roleIn(one.workspace()).isPresent()).orElseThrow(Absent::new);
        this.check(role, flow.workspace());
        return flow;
    }

    /** @throws Forbidden for all but the admins of the whole application */
    public void checkAdmin()
    {
        if (!this.grants().isAdmin())
            throw new Forbidden("Only an admin of the whole playground can do this");
    }
}
