package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.access.Member;
import com.noleme.flow.playground.engine.access.People;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.workspace.Badge;
import com.noleme.flow.playground.engine.workspace.Reachable;
import com.noleme.flow.playground.engine.workspace.Workspace;
import com.noleme.flow.playground.engine.workspace.Workspaces;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import org.jboss.resteasy.reactive.RestQuery;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Path("api/workspaces")
@RunOnVirtualThread
public class WorkspaceResource
{
    private final Workspaces workspaces;
    private final People people;
    private final Access access;

    /* How many people a search shows. The rest takes a longer search */
    private static final int PEOPLE_FOUND = 20;

    WorkspaceResource(Workspaces workspaces, People people, Access access)
    {
        this.workspaces = workspaces;
        this.people = people;
        this.access = access;
    }

    /** Those that whoever asks may see. */
    @GET
    public Answer<List<Workspace>> all()
    {
        var grants = this.access.grants();
        return Answer.of(this.workspaces.all().stream().filter(one -> grants.maySee(one.id())).toList());
    }

    @POST
    public Answer<Workspace> create(NewWorkspace workspace)
    {
        this.access.checkAdmin();
        return Answer.of(this.workspaces.create(workspace.name(), Objects.requireNonNullElse(workspace.description(), "")));
    }

    @GET
    @Path("{id}")
    public Answer<Workspace> one(String id)
    {
        this.access.check(Role.VIEWER, id);
        return Answer.of(this.workspaces.get(id));
    }

    @PUT
    @Path("{id}")
    public Answer<Workspace> save(String id, Edited edited)
    {
        this.access.check(Role.ADMIN, id);
        return Answer.of(this.workspaces.save(id, edited.version(), edited.name(), edited.description(), edited.badge().orElse(Badge.NONE), edited.yaml()));
    }

    @DELETE
    @Path("{id}")
    public void delete(String id)
    {
        this.access.checkAdmin();
        this.workspaces.delete(id);
    }

    /** The connections that its flows would share with that text. */
    @POST
    @Path("{id}/check")
    public Answer<List<Reachable>> check(String id, Text text)
    {
        this.access.check(Role.VIEWER, id);
        return Answer.of(this.workspaces.check(id, text.yaml()));
    }

    /** Those who were given a role in it. The admins of the application have one everywhere, and aren't there. */
    @GET
    @Path("{id}/members")
    public Answer<List<Member>> members(String id)
    {
        this.access.check(Role.ADMIN, id);
        return Answer.of(this.people.members(id));
    }

    /**
     * Who could be one: those who signed in at least once.
     *
     * @param like a part of their name or of their email
     */
    @GET
    @Path("{id}/people")
    public Answer<List<Member>> people(String id, @RestQuery @DefaultValue("") String like)
    {
        this.access.checkAdmin();
        return Answer.of(this.people.find(id, like, PEOPLE_FOUND));
    }

    @PUT
    @Path("{id}/members/{person}")
    public void join(String id, String person, Given given)
    {
        this.access.checkAdmin();
        this.people.join(this.workspaces.get(id).id(), person, given.role());
    }

    @DELETE
    @Path("{id}/members/{person}")
    public void leave(String id, String person)
    {
        this.access.checkAdmin();
        this.people.leave(id, person);
    }

    record NewWorkspace(String name, String description) {}
    /**
     * @param version the one that was edited
     * @param badge none if it is left out
     */
    public record Edited(long version, String name, String description, Optional<Badge> badge, String yaml) {}
    public record Text(String yaml) {}
    record Given(Role role) {}
}
