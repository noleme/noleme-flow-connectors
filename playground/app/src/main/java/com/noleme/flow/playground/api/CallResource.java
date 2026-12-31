package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.connect.module.definition.InvalidFlow.Problem;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.playground.api.access.Access;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.endpoint.Endpoint.Verb;
import com.noleme.flow.playground.engine.endpoint.Endpoints;
import com.noleme.flow.playground.engine.endpoint.FailedCall;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Where programs call the flows that are APIs. The answer is the result itself, as the endpoint of the flow says.
 * <p>
 * A body is an object in JSON, with the inputs by key, whatever its type is said to be. Nothing is the same as an empty one.
 */
@Path("api/flows/run/{id}")
@RunOnVirtualThread
public class CallResource
{
    private final Endpoints endpoints;
    private final Access access;

    /** What comes before the id of a flow. */
    static final String PATH = "/api/flows/run/";
    /** The id of the run that made the answer, or that failed to. */
    static final String RUN = "X-Run-Id";
    /** Of an answer that was made for another call, in seconds. */
    private static final String AGE = "Age";

    CallResource(Endpoints endpoints, Access access)
    {
        this.endpoints = endpoints;
        this.access = access;
    }

    @GET
    public Response get(String id, @Context UriInfo address)
    {
        return this.call(Verb.GET, id, inputs(address));
    }

    @POST
    public Response post(String id, String body)
    {
        return this.call(Verb.POST, id, inputs(body));
    }

    @PUT
    public Response put(String id, String body)
    {
        return this.call(Verb.PUT, id, inputs(body));
    }

    @PATCH
    public Response patch(String id, String body)
    {
        return this.call(Verb.PATCH, id, inputs(body));
    }

    @DELETE
    public Response delete(String id, @Context UriInfo address)
    {
        return this.call(Verb.DELETE, id, inputs(address));
    }

    /** @throws FailedCall if the run gave no answer */
    private Response call(Verb verb, String id, ObjectNode inputs)
    {
        var answered = this.endpoints.call(this.access.flow(Role.CALLER, id), verb, inputs);
        var response = answered.text()
            .map(text -> Response.ok(text, switch (answered.format()) {
                case JSON -> MediaType.APPLICATION_JSON_TYPE;
                case TEXT -> MediaType.TEXT_PLAIN_TYPE.withCharset("UTF-8");
            }))
            .orElseGet(Response::noContent)
        ;
        answered.age().ifPresent(age -> response.header(AGE, age.toSeconds()));
        /* What is between a program and this server could keep the answer to a GET, and give it to those who can't call the flow */
        return response.header(RUN, answered.run()).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    /** An input that is there several times has a line for each, as someone types a list. */
    private static ObjectNode inputs(UriInfo address)
    {
        var inputs = JsonNodeFactory.instance.objectNode();
        address.getQueryParameters().forEach((key, values) -> inputs.put(key, String.join("\n", values)));
        return inputs;
    }

    private static ObjectNode inputs(String body)
    {
        if (body == null || body.isBlank())
            return JsonNodeFactory.instance.objectNode();
        try {
            if (Items.EXACT.readTree(body) instanceof ObjectNode inputs)
                return inputs;
        }
        catch (JacksonException _) {
            /* Told below, as what isn't an object */
        }
        throw new InvalidFlow(List.of(Problem.ofFlow("The inputs of a call are an object in JSON, such as {\"day\": \"2026-12-25\"}")));
    }
}
