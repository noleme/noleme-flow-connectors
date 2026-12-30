package com.noleme.flow.playground.sample.demo;

import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

import java.util.Optional;

/** The annotation of Quarkus for this compares texts: with FALSE or 0, which the rest of the configuration reads as false too, everything would be there. */
final class DemoRequests
{
    private final boolean isDemo;

    DemoRequests(@ConfigProperty(name = "playground.demo") boolean isDemo)
    {
        this.isDemo = isDemo;
    }

    @OnlyWithDemo
    @ServerRequestFilter
    Optional<Response> check()
    {
        return this.isDemo ? Optional.empty() : Optional.of(Response.status(Response.Status.NOT_FOUND).build());
    }
}
