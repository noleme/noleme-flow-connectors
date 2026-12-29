package com.noleme.flow.playground.api.mcp;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.net.URI;
import java.util.List;

/**
 * Refuses what other sites send, as LocalRequests does for the rest of the API, which these requests don't go through. An agent adds no
 * header, but a browser always tells which site a request comes from.
 */
@Singleton
final class McpRequests
{
    private static final int FIRST = 100;

    void guard(
        @Observes Filters filters,
        @ConfigProperty(name = "playground.hosts") List<String> hosts,
        @ConfigProperty(name = "quarkus.mcp.server.http.root-path") String root
    )
    {
        filters.register(context -> {
            var path = context.normalizedPath();
            if ((path.equals(root) || path.startsWith(root + "/")) && !isLocal(context, hosts))
                context.response().setStatusCode(403).end();
            else
                context.next();
        }, FIRST);
    }

    private static boolean isLocal(RoutingContext context, List<String> hosts)
    {
        var origin = context.request().getHeader("Origin");
        return origin == null || hosts.contains(hostOf(origin));
    }

    /** Empty for a page without a site, which tells null. */
    private static String hostOf(String origin)
    {
        try {
            return String.valueOf(URI.create(origin).getHost());
        }
        catch (IllegalArgumentException _) {
            return "";
        }
    }
}
