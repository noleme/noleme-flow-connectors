package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.definition.InvalidFlow;
import com.noleme.flow.playground.engine.Absent;
import com.noleme.flow.playground.engine.Conflict;
import com.noleme.flow.playground.engine.InvalidName;
import com.noleme.flow.playground.engine.access.Forbidden;
import com.noleme.flow.playground.engine.access.key.InvalidLifetime;
import com.noleme.flow.playground.engine.activation.RefusedActivation;
import com.noleme.flow.playground.engine.endpoint.FailedCall;
import com.noleme.flow.playground.engine.endpoint.WrongVerb;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import java.util.Map;

/**
 * What the page is told when something is refused. Anything else is a bug: a 500, and a stack trace in the server's log.
 */
final class Errors
{
    @ServerExceptionMapper
    Response refused(RefusedActivation e)
    {
        return error(400, e.getMessage(), Map.of("problems", e.problems()));
    }

    @ServerExceptionMapper
    Response invalid(InvalidFlow e)
    {
        return error(400, e.getMessage(), Map.of("problems", e.problems()));
    }

    @ServerExceptionMapper
    Response invalid(InvalidBody e)
    {
        return error(400, e.getMessage(), Map.of());
    }

    @ServerExceptionMapper
    Response invalid(InvalidName e)
    {
        return error(400, e.getMessage(), Map.of());
    }

    @ServerExceptionMapper
    Response invalid(InvalidLifetime e)
    {
        return error(400, e.getMessage(), Map.of());
    }

    @ServerExceptionMapper
    Response absent(Absent e)
    {
        return error(404, e.getMessage(), Map.of());
    }

    @ServerExceptionMapper
    Response forbidden(Forbidden e)
    {
        return error(403, e.getMessage(), Map.of());
    }

    @ServerExceptionMapper
    Response conflict(Conflict e)
    {
        return error(409, e.getMessage(), Map.of());
    }

    @ServerExceptionMapper
    Response wrong(WrongVerb e)
    {
        return Response.fromResponse(error(405, e.getMessage(), Map.of())).header(HttpHeaders.ALLOW, e.right()).build();
    }

    @ServerExceptionMapper
    Response failed(FailedCall e)
    {
        var status = switch (e.reason()) {
            case BUSY, STOPPING -> 503;
            case FAILED -> 502;
            case TOO_LONG -> 504;
        };
        var answer = Response.fromResponse(error(status, e.getMessage(), e.run().<Map<String, Object>>map(run -> Map.of("run", run)).orElse(Map.of())));
        e.run().ifPresent(run -> answer.header(CallResource.RUN, run));
        return answer.build();
    }

    static Response error(int status, String message, Map<String, Object> metadata)
    {
        return Response.status(status).type(MediaType.APPLICATION_JSON_TYPE).entity(Answer.error(message, metadata)).build();
    }
}
