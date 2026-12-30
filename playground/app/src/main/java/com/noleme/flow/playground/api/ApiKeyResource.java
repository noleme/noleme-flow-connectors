package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.access.key.ApiKey;
import com.noleme.flow.playground.engine.access.key.ApiKeys;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import org.jboss.resteasy.reactive.RestQuery;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Everyone has their own API keys. The admins of the application also see those of others, and remove them. */
@Path("api/keys")
@RunOnVirtualThread
public class ApiKeyResource
{
    private final ApiKeys keys;
    private final Access access;

    ApiKeyResource(ApiKeys keys, Access access)
    {
        this.keys = keys;
        this.access = access;
    }

    /** @param all those of everyone, for an admin */
    @GET
    public Answer<Listed> all(@RestQuery @DefaultValue("false") boolean all)
    {
        var owner = this.access.user();
        if (all)
            this.access.checkAdmin();
        return Answer.of(new Listed(all ? this.keys.all() : this.keys.of(owner), this.keys.longest().toDays()));
    }

    /** The only answer that has the key itself. */
    @POST
    public Answer<ApiKeys.Made> make(Wanted wanted)
    {
        var owner = this.access.user();
        wanted.workspace().ifPresent(one -> this.access.check(wanted.role(), one));
        return Answer.of(this.keys.make(owner, wanted.name(), wanted.role(), wanted.workspace(), Duration.ofDays(wanted.days())));
    }

    @DELETE
    @Path("{id}")
    public void remove(String id)
    {
        this.keys.remove(id, Optional.of(this.access.user()).filter(_ -> !this.access.grants().isAdmin()));
    }

    /** @param longest for how many days a new one can work, at most */
    record Listed(List<ApiKey> keys, long longest) {}
    /**
     * @param role the highest one that it has
     * @param workspace the only one that it's for. Without one, it's for all those of its owner
     * @param days how long it works
     */
    record Wanted(String name, Role role, Optional<String> workspace, int days) {}
}
