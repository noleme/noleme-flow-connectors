package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.endpoint.Endpoint;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Format;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Verb;
import com.noleme.flow.playground.engine.endpoint.Endpoints;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * How programs call a flow. {@link CallResource} answers the calls themselves.
 */
@Path("api/flows/{id}/endpoint")
@RunOnVirtualThread
public class EndpointResource
{
    private final Endpoints endpoints;
    private final Access access;

    EndpointResource(Endpoints endpoints, Access access)
    {
        this.endpoints = endpoints;
        this.access = access;
    }

    /** Empty if it has none. */
    @GET
    public Answer<Optional<Told>> one(String id)
    {
        var flow = this.access.flow(Role.VIEWER, id);
        return Answer.of(this.endpoints.find(flow.id()).map(endpoint -> told(endpoint, endpoint.isOn() ? this.endpoints.problems(flow, endpoint) : List.of())));
    }

    @PUT
    public Answer<Told> set(String id, Wanted wanted)
    {
        SavedFlow flow = this.access.flow(Role.OPERATOR, id);
        return Answer.of(told(this.endpoints.set(flow, wanted.verb(), wanted.result(), wanted.format(), wanted.asked(), wanted.inputs(), Optional.ofNullable(wanted.cacheSeconds()), wanted.isOn()), List.of()));
    }

    /** What it would be. */
    @POST
    @Path("check")
    public Answer<Told> check(String id, Wanted wanted)
    {
        SavedFlow flow = this.access.flow(Role.VIEWER, id);
        return Answer.of(told(this.endpoints.check(flow, wanted.verb(), wanted.result(), wanted.format(), wanted.asked(), wanted.inputs(), Optional.ofNullable(wanted.cacheSeconds()), wanted.isOn()), List.of()));
    }

    @DELETE
    public void remove(String id)
    {
        this.endpoints.remove(this.access.flow(Role.OPERATOR, id).id());
    }

    private static Told told(Endpoint endpoint, List<Problem> problems)
    {
        return new Told(endpoint, CallResource.PATH + endpoint.flow(), problems);
    }

    /**
     * @param verb {@code POST} if it's null
     * @param cacheSeconds null if each call runs the flow
     */
    public record Wanted(Verb verb, String result, Format format, Set<String> asked, Map<String, String> inputs, Integer cacheSeconds, boolean isOn)
    {
        public Wanted
        {
            verb = Objects.requireNonNullElse(verb, Verb.POST);
            format = Objects.requireNonNullElse(format, Format.JSON);
            asked = Objects.requireNonNullElse(asked, Set.of());
            inputs = Objects.requireNonNullElse(inputs, Map.of());
        }
    }

    /**
     * @param path where to call it, on this server
     * @param problems why calls are refused, although it's on
     */
    public record Told(Endpoint endpoint, String path, List<Problem> problems) {}
}
