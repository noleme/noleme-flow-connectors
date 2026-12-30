package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.access.People;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.access.User;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;

import java.util.List;
import java.util.Optional;

/** Those who signed in, and their role in the application. Only its admins decide of it. */
@Path("api/users")
@RunOnVirtualThread
public class UserResource
{
    private final People people;
    private final Access access;

    UserResource(People people, Access access)
    {
        this.people = people;
        this.access = access;
    }

    /** By name. */
    @GET
    public Answer<List<User>> all()
    {
        this.access.checkAdmin();
        return Answer.of(this.people.users(this.access.user()));
    }

    @PUT
    @Path("{id}/role")
    public void give(String id, Given given)
    {
        this.access.checkAdmin();
        this.people.give(this.access.user(), id, Optional.of(given.role()));
    }

    /** What the identity provider gives them stays. */
    @DELETE
    @Path("{id}/role")
    public void takeBack(String id)
    {
        this.access.checkAdmin();
        this.people.give(this.access.user(), id, Optional.empty());
    }

    record Given(Role role) {}
}
