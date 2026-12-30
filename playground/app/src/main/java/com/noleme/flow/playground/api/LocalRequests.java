package com.noleme.flow.playground.api;

import com.noleme.flow.playground.api.access.ApiKeyRequests;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Refuses what other sites send, with or without a login. A site that is open in the browser can send requests here, but can't
 * add a header to them. If it gives its own name this machine's address, Quarkus refuses that name: see playground.hosts.
 */
final class LocalRequests
{
    private static final List<String> OWN_HEADERS = List.of("X-Requested-With", ApiKeyRequests.HEADER);
    private static final List<String> CALLED = List.of(CallResource.PATH, "/demo/", "/partner/");

    @ServerRequestFilter(preMatching = true)
    Optional<Response> check(ContainerRequestContext request)
    {
        boolean isRead = List.of("GET", "HEAD", "OPTIONS").contains(request.getMethod());
        if (isRead || isCall(request) || OWN_HEADERS.stream().anyMatch(header -> request.getHeaderString(header) != null))
            return Optional.empty();
        return Optional.of(Response.status(403).entity(Answer.error("This request doesn't come from the page of the playground", Map.of())).type("application/json").build());
    }

    /** A program that calls a flow, or a flow that calls the demo, whatever its headers are: only a browser tells which site a request comes from. A site can't send JSON either, unless this one agrees. */
    private static boolean isCall(ContainerRequestContext request)
    {
        if (CALLED.stream().noneMatch(request.getUriInfo().getPath()::startsWith))
            return false;
        var type = Optional.ofNullable(request.getMediaType());
        return request.getHeaderString("Origin") == null || type.filter(sent -> (sent.getType() + "/" + sent.getSubtype()).equalsIgnoreCase(MediaType.APPLICATION_JSON)).isPresent();
    }
}
