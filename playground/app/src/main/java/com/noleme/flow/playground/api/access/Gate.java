package com.noleme.flow.playground.api.access;

import com.noleme.flow.playground.engine.access.Grants;
import com.noleme.flow.playground.engine.access.People;
import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.access.RoleMapping;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * With a login, lets in those who signed in, and finds what each may do. Someone who has no role gets the page, which tells them so, and
 * nothing else.
 */
@Singleton
final class Gate implements HttpSecurityPolicy
{
    private final boolean isLogin;
    private final RoleMapping mapping;
    private final People people;
    /* What needs a role, unless it's about whoever asks */
    private final List<String> held;

    /* The script of the page, which goes to sign in, what flows read and write as the demo, where agents learn how to sign in, and the way out */
    private static final List<String> OPEN = List.of("/assets/", "/favicon.svg", "/partner/", "/demo/", "/.well-known/", "/logout");
    private static final String ME = "/api/me";
    private static final Logger logger = LoggerFactory.getLogger(Gate.class);

    Gate(
        @ConfigProperty(name = "playground.login.enabled") boolean isLogin,
        @ConfigProperty(name = "quarkus.mcp.server.http.root-path") String tools,
        RoleMapping mapping,
        People people
    )
    {
        this.isLogin = isLogin;
        this.mapping = mapping;
        this.people = people;
        this.held = List.of("/api/", tools);
    }

    /** @param host the address that the playground listens on */
    void started(@Observes StartupEvent event, @ConfigProperty(name = "quarkus.http.host") String host)
    {
        if (!this.isLogin && !isOnlyHere(host))
            logger.warn("The login is off, and the playground listens on {}: whoever can reach its port is an admin. Turn the login on, or make sure that only the server itself can reach the port", host);
    }

    /** Whether only this machine can reach what listens on that address. */
    static boolean isOnlyHere(String host)
    {
        try {
            return InetAddress.getByName(host).isLoopbackAddress();
        }
        catch (UnknownHostException _) {
            return false;
        }
    }

    @Override
    public Uni<CheckResult> checkPermission(RoutingContext request, Uni<SecurityIdentity> identity, AuthorizationRequestContext context)
    {
        if (!this.isLogin || isIn(OPEN, request.normalizedPath()))
            return CheckResult.permit();
        return context.runBlocking(request, identity, this::check);
    }

    private CheckResult check(RoutingContext request, SecurityIdentity identity)
    {
        if (identity.isAnonymous())
            return CheckResult.DENY;
        var person = this.personOf(identity);
        /* An API key brings its own */
        var grants = Optional.ofNullable(identity.<Grants>getAttribute(Access.GRANTS)).orElseGet(() -> this.people.grantsOf(person));
        var path = request.normalizedPath();
        return new CheckResult(
            grants.isAny() || path.equals(ME) || !isIn(this.held, path),
            QuarkusSecurityIdentity.builder(identity).addAttribute(Access.PERSON, person).addAttribute(Access.GRANTS, grants).build()
        );
    }

    /** An assistant or an API key brings the person that it works for. */
    private Person personOf(SecurityIdentity identity)
    {
        return Optional.ofNullable(identity.<Person>getAttribute(Access.PERSON)).orElseGet(() -> this.personOf(identity, (JsonWebToken) identity.getPrincipal()));
    }

    private Person personOf(SecurityIdentity identity, JsonWebToken token)
    {
        var email = token.<String>claim(Claims.email);
        /* Some providers tell it as a text */
        var isTheirs = token.claim(Claims.email_verified).map(Object::toString).filter("true"::equals).isPresent();
        return new Person(
            token.getIssuer(),
            token.getSubject(),
            Stream.of("name", "preferred_username").flatMap(claim -> token.<String>claim(claim).stream()).findFirst(),
            email,
            this.mapping.roleOf(identity.getRoles(), email.filter(_ -> isTheirs))
        );
    }

    private static boolean isIn(List<String> paths, String path)
    {
        return paths.stream().anyMatch(path::startsWith);
    }
}
