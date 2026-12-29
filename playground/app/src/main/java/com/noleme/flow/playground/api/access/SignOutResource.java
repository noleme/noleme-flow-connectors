package com.noleme.flow.playground.api.access;

import io.quarkus.oidc.IdTokenCredential;
import io.quarkus.oidc.OidcConfigurationMetadata;
import io.quarkus.oidc.OidcSession;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.net.URI;
import java.util.Optional;

/** Ends the session here, and the one at the identity provider if it can end it. */
@Path("logout")
public class SignOutResource
{
    private final OidcSession session;
    private final SecurityIdentity identity;
    private final String client;

    /* Where Quarkus keeps what the provider tells about itself */
    private static final String METADATA = "configuration-metadata";
    /* The page itself would go to the provider, which could sign them in again at once */
    private static final String SIGNED_OUT = """
        <!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><meta name="color-scheme" content="light dark"><title>Signed out</title>
        <body style="font: 16px system-ui; display: grid; place-content: center; min-height: 90vh; text-align: center"><h1>You are signed out</h1><p><a href="/">Sign in again</a></p></body></html>
        """;

    SignOutResource(OidcSession session, SecurityIdentity identity, @ConfigProperty(name = "playground.login.client") String client)
    {
        this.session = session;
        this.identity = identity;
        this.client = client;
    }

    @GET
    public Uni<Response> signOut(@Context UriInfo here)
    {
        var token = Optional.ofNullable(this.identity.getCredential(IdTokenCredential.class));
        if (token.isEmpty())
            return Uni.createFrom().item(signedOut());
        var there = Optional.ofNullable(this.identity.<OidcConfigurationMetadata>getAttribute(METADATA))
            .flatMap(metadata -> Optional.ofNullable(metadata.getEndSessionUri()))
            .map(end -> this.end(end, token.get(), here));
        return this.session.logout().map(_ -> there.map(uri -> Response.seeOther(uri).build()).orElseGet(SignOutResource::signedOut));
    }

    /** The provider comes back here once it's done, and there is no session any more. */
    private URI end(String address, IdTokenCredential token, UriInfo here)
    {
        return UriBuilder.fromUri(address)
            .queryParam("id_token_hint", token.getToken())
            .queryParam("client_id", this.client)
            .queryParam("post_logout_redirect_uri", here.getAbsolutePath())
            .build();
    }

    private static Response signedOut()
    {
        return Response.ok(SIGNED_OUT, MediaType.TEXT_HTML_TYPE).build();
    }
}
