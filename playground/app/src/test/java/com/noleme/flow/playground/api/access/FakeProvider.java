package com.noleme.flow.playground.api.access;

import com.noleme.flow.connect.module.definition.Formats;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import org.jose4j.jwk.JsonWebKey.OutputControlLevel;
import org.jose4j.jwk.RsaJsonWebKey;
import org.jose4j.jwk.RsaJwkGenerator;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.lang.JoseException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * An identity provider that takes anyone's word: the code of a sign-in, and its refresh token, are who they say they are. It has no page to sign
 * in with: the test comes back from it by itself. As some real ones do, it takes a refresh token only once.
 */
public final class FakeProvider implements QuarkusTestResourceLifecycleManager
{
    private HttpServer server;
    private RsaJsonWebKey key;
    private final Set<String> refreshed = ConcurrentHashMap.newKeySet();

    static final String CLIENT = "playground";
    /** The group of those whose tokens expire almost at once. */
    static final String BRIEF = "brief";
    static final Duration BRIEFLY = Duration.ofSeconds(3);

    /** @param isChecked whether the provider checked that the email is theirs */
    public record Someone(String id, String name, String email, boolean isChecked, List<String> groups)
    {
        String code()
        {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Formats.JSON.writeValueAsBytes(this));
        }

        static Someone of(String code)
        {
            return Formats.JSON.readValue(Base64.getUrlDecoder().decode(code), Someone.class);
        }
    }

    @Override
    public Map<String, String> start()
    {
        try {
            this.key = RsaJwkGenerator.generateJwk(2048);
            this.key.setKeyId("k");
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        }
        catch (IOException | JoseException e) {
            throw new IllegalStateException(e);
        }
        this.server.createContext("/.well-known/openid-configuration", asked -> answer(asked, Map.of(
            "issuer", this.address(),
            "authorization_endpoint", this.address() + "/authorize",
            "token_endpoint", this.address() + "/token",
            "jwks_uri", this.address() + "/keys",
            "end_session_endpoint", this.address() + "/end"
        )));
        this.server.createContext("/keys", asked -> answer(asked, Map.of("keys", List.of(this.key.toParams(OutputControlLevel.PUBLIC_ONLY)))));
        this.server.createContext("/token", this::exchange);
        this.server.createContext("/agent", asked -> {
            var given = formOf(asked.getRequestURI().getRawQuery());
            answer(asked, Map.of("token", this.token(Someone.of(given.get("code")), given.get("audience"))));
        });
        this.server.start();
        return Map.of(
            "playground.login.enabled", "true",
            "playground.login.server", this.address(),
            "playground.login.client", CLIENT,
            "playground.login.secret", "a secret of the tests, which is long enough",
            "playground.login.roles.admin", "data-admins,boss@example.com",
            "playground.login.roles.viewer", "staff"
        );
    }

    @Override
    public void stop()
    {
        this.server.stop(0);
    }

    private void exchange(HttpExchange asked) throws IOException
    {
        var given = formOf(new String(asked.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        var refresh = given.get("refresh_token");
        if (refresh != null && !this.refreshed.add(refresh))
        {
            answer(asked, 400, Map.of("error", "invalid_grant"));
            return;
        }
        var code = given.getOrDefault("code", refresh).split("~")[0];
        var someone = Someone.of(code);
        var token = this.token(someone, CLIENT);
        answer(asked, Map.of("id_token", token, "access_token", token, "refresh_token", code + "~" + UUID.randomUUID(), "token_type", "Bearer", "expires_in", lifeOf(someone).toSeconds()));
    }

    private String token(Someone someone, String audience)
    {
        var claims = new HashMap<String, Object>(Map.of(
            "iss", this.address(), "aud", audience, "sub", someone.id(), "iat", Instant.now().getEpochSecond(), "exp", Instant.now().plus(lifeOf(someone)).getEpochSecond(),
            "name", someone.name(), "email", someone.email(), "email_verified", someone.isChecked(), "groups", someone.groups()
        ));
        var signed = new JsonWebSignature();
        signed.setAlgorithmHeaderValue(AlgorithmIdentifiers.RSA_USING_SHA256);
        signed.setKeyIdHeaderValue("k");
        signed.setKey(this.key.getPrivateKey());
        signed.setPayload(Formats.JSON.writeValueAsString(claims));
        try {
            return signed.getCompactSerialization();
        }
        catch (JoseException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Duration lifeOf(Someone someone)
    {
        return someone.groups().contains(BRIEF) ? BRIEFLY : Duration.ofMinutes(5);
    }

    private String address()
    {
        return "http://127.0.0.1:" + this.server.getAddress().getPort();
    }

    static Map<String, String> formOf(String text)
    {
        return Arrays.stream(text.split("&")).map(part -> part.split("=", 2))
            .collect(Collectors.toMap(part -> part[0], part -> URLDecoder.decode(part[1], StandardCharsets.UTF_8)));
    }

    private static void answer(HttpExchange asked, Object content)
    {
        answer(asked, 200, content);
    }

    private static void answer(HttpExchange asked, int status, Object content)
    {
        try (asked) {
            var body = Formats.JSON.writeValueAsBytes(content);
            asked.getResponseHeaders().set("Content-Type", "application/json");
            asked.sendResponseHeaders(status, body.length);
            asked.getResponseBody().write(body);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
