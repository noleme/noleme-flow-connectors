package com.noleme.flow.playground.api.access;

import com.noleme.flow.playground.engine.access.key.ApiKeys;
import com.noleme.flow.playground.engine.access.key.ApiKeys.Bearer;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.security.spi.runtime.BlockingSecurityExecutor;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Optional;

/**
 * A script or an agent that brings an API key acts for its owner, within what the key allows.
 */
@Singleton
public final class ApiKeyRequests implements HttpAuthenticationMechanism
{
    private final ApiKeys keys;
    private final BlockingSecurityExecutor executor;
    private final boolean isLogin;

    /** Another site can't add it to a request, no more than the one that the page adds. */
    public static final String HEADER = "X-API-Key";

    ApiKeyRequests(ApiKeys keys, BlockingSecurityExecutor executor, @ConfigProperty(name = "playground.login.enabled") boolean isLogin)
    {
        this.keys = keys;
        this.executor = executor;
        this.isLogin = isLogin;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext request, IdentityProviderManager identities)
    {
        return this.keyOf(request)
            .map(key -> this.executor.executeBlocking(() -> this.keys.bearerOf(key).map(ApiKeyRequests::identityOf).orElseThrow(() -> new AuthenticationFailedException("There is no such key, or it expired"))))
            .orElseGet(() -> Uni.createFrom().nullItem());
    }

    /** A script can't sign in at the provider: it's only told that the key doesn't work. */
    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext request)
    {
        return Uni.createFrom().optional(this.keyOf(request).map(_ -> new ChallengeData(HttpResponseStatus.UNAUTHORIZED.code())));
    }

    /** Before the provider's. */
    @Override
    public int getPriority()
    {
        return DEFAULT_PRIORITY + 100;
    }

    private Optional<String> keyOf(RoutingContext request)
    {
        return Optional.ofNullable(request.request().getHeader(HEADER)).filter(_ -> this.isLogin);
    }

    private static SecurityIdentity identityOf(Bearer bearer)
    {
        return QuarkusSecurityIdentity.builder()
            .setPrincipal(new QuarkusPrincipal(bearer.person().subject()))
            .addAttribute(Access.PERSON, bearer.person())
            .addAttribute(Access.GRANTS, bearer.grants())
            .addAttribute(Access.IS_KEY, true)
            .build();
    }
}
