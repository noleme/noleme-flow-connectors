package com.noleme.flow.playground.api.access;

import com.noleme.flow.playground.api.Answer;
import com.noleme.flow.playground.api.InvalidBody;
import com.noleme.flow.playground.engine.access.People;
import com.noleme.flow.playground.engine.access.Preferences;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.workspace.Workspace;
import com.noleme.flow.playground.engine.workspace.Workspaces;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Who has the page open, for it to show what they can do. */
@Path("api/me")
@RunOnVirtualThread
public class MeResource
{
    private final Access access;
    private final Workspaces workspaces;
    private final People people;
    private final boolean isLogin;

    /** Of the workspaces that the configuration describes, the one whose flows need nothing to run. */
    private static final String DEMO = "demo";
    private static final Pattern NAME = Pattern.compile("[a-z-]{1,40}");
    /* A demo is for those who have nothing else */
    private static final Comparator<Workspace> FROM_HOME = Comparator.<Workspace, Boolean>comparing(one -> !one.id().equals(Workspace.DEFAULT))
        .thenComparing(Workspace::isDemo)
        .thenComparing(one -> !one.id().equals(DEMO))
        .thenComparing(Workspace::id);

    MeResource(Access access, Workspaces workspaces, People people, @ConfigProperty(name = "playground.login.enabled") boolean isLogin)
    {
        this.access = access;
        this.workspaces = workspaces;
        this.people = people;
        this.isLogin = isLogin;
    }

    @GET
    public Answer<Me> me()
    {
        var person = this.access.person();
        var grants = this.access.grants();
        var home = this.workspaces.all().stream().filter(one -> grants.maySee(one.id())).min(FROM_HOME).map(Workspace::id);
        var known = Optional.of(person).filter(_ -> this.isLogin);
        return Answer.of(new Me(this.isLogin, known.map(this.people::idOf), person.shownAs(), person.email(), grants.isAdmin(), grants.mayChat(), grants.roles(), home, known.flatMap(this.people::preferencesOf)));
    }

    /** In place of those that they had. Without a login, only the browser keeps them. */
    @PUT
    @Path("preferences")
    public void prefer(Preferences preferences)
    {
        var person = this.access.user();
        if (preferences.theme() == null || !Stream.concat(Stream.of(preferences.theme()), preferences.tool().stream()).allMatch(name -> NAME.matcher(name).matches()))
            throw new InvalidBody("The name of a theme or of a tool has small letters and -, 40 of them at most");
        this.people.prefer(person, preferences);
    }

    /**
     * @param isLogin whether there is a login. Without one, whoever has the page open is an admin
     * @param id empty without one, where nobody is told from anybody else
     * @param isAdmin whether they are one in all workspaces
     * @param mayChat whether the assistant is for them
     * @param roles those that they have in each workspace otherwise, by its id
     * @param home the workspace to start from. Empty for someone who can't open any
     * @param preferences empty as long as they chose nothing
     */
    public record Me(boolean isLogin, Optional<String> id, String name, Optional<String> email, boolean isAdmin, boolean mayChat, Map<String, Role> roles, Optional<String> home, Optional<Preferences> preferences) {}
}
