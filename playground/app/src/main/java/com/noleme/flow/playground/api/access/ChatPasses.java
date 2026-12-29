package com.noleme.flow.playground.api.access;

import com.noleme.flow.playground.engine.access.Person;
import com.noleme.flow.playground.engine.chat.Chats;
import com.noleme.flow.playground.engine.chat.assistant.Assistant;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Optional;

/**
 * The assistant of the page has no login of its own: with the pass of a chat, it calls the tools as the person of that chat.
 */
@Singleton
final class ChatPasses implements HttpAuthenticationMechanism
{
    private final Chats chats;
    private final String tools;

    ChatPasses(Chats chats, @ConfigProperty(name = "quarkus.mcp.server.http.root-path") String tools)
    {
        this.chats = chats;
        this.tools = tools;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext request, IdentityProviderManager identities)
    {
        /* Only for the tools, which ask the person before they change something */
        return Uni.createFrom().optional(Optional.ofNullable(request.request().getHeader(Assistant.PASS))
            .filter(_ -> request.normalizedPath().startsWith(this.tools))
            .flatMap(this.chats::personOf)
            .map(ChatPasses::identityOf)
        );
    }

    /** Nobody is asked for one. */
    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext request)
    {
        return Uni.createFrom().nullItem();
    }

    private static SecurityIdentity identityOf(Person person)
    {
        return QuarkusSecurityIdentity.builder().setPrincipal(new QuarkusPrincipal(person.subject())).addAttribute(Access.PERSON, person).build();
    }
}
