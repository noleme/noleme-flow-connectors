package com.noleme.flow.connect.commons;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Where a server is, and how to log in to it, with the names of the secrets rather than their values.
 */
public record HttpApi(
    @JsonPropertyDescription("The base address. Steps then use paths under it and can't reach other addresses. If empty, steps use full addresses") Optional<URI> base,
    @JsonPropertyDescription("Sent with each request as a bearer token") Optional<Secret> token,
    @JsonPropertyDescription("A user and a password, sent with each request (HTTP Basic)") Optional<Login> login,
    @JsonPropertyDescription("A key, sent with each request in a header of its own") Optional<Key> key,
    @JsonPropertyDescription("The format to request, such as `application/json`") Optional<String> accept,
    @JsonPropertyDescription("Other headers, sent with each request, such as the version of the API to use. They aren't for passwords, which are secrets") Optional<List<Header>> headers,
    @JsonPropertyDescription("The name sent with each request, to say who is asking. Some APIs ask for the name of your application, and a way to contact you") @JsonProperty(defaultValue = "noleme-flow") String agent,
    @JsonPropertyDescription("The time limit for a full response. Raise it for large downloads and for responses that never end") @JsonProperty(defaultValue = "PT2M") Duration timeout,
    @JsonPropertyDescription("How long to wait for the server to accept a connection") @JsonProperty(defaultValue = "PT30S") Duration connectTimeout
)
{
    public record Login(String user, Secret password) {}
    public record Key(
        @JsonPropertyDescription("The name of the header that the server reads") @JsonProperty(defaultValue = "X-Api-Key") String header,
        Secret value
    ) {}

    public record Header(String name, String value) {}

    public HttpApi
    {
        if (base.isEmpty() && (token.isPresent() || login.isPresent() || key.isPresent()))
            throw new IllegalArgumentException("a token, a login or a key needs a base: it would be sent to any address");
        if (token.isPresent() && login.isPresent())
            throw new IllegalArgumentException("token and login can't be used together: both are sent in the same header");
        if (base.isPresent() && !List.of("http", "https").contains(String.valueOf(base.get().getScheme())))
            throw new IllegalArgumentException("base starts with http:// or https://");
    }

    /** With a base address, a redirection isn't followed: it could lead anywhere. */
    public HttpSession open(SecretResolver secrets)
    {
        var headers = this.headers(secrets);
        var client = HttpClient.newBuilder().connectTimeout(this.connectTimeout).followRedirects(this.base.isPresent() ? Redirect.NEVER : Redirect.NORMAL).build();
        return new HttpSession(client, this.base, headers, this.timeout);
    }

    Map<String, String> headers(SecretResolver secrets)
    {
        /* However each is written: the one that signs in wins */
        var headers = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        this.headers.orElse(List.of()).forEach(header -> headers.put(header.name(), header.value()));
        headers.put("User-Agent", this.agent);
        this.accept.ifPresent(accept -> headers.put("Accept", accept));
        this.token.ifPresent(token -> headers.put("Authorization", "Bearer " + secrets.require(token.secret())));
        this.login.ifPresent(login -> headers.put("Authorization", "Basic " + Base64.getEncoder().encodeToString((login.user() + ":" + secrets.require(login.password().secret())).getBytes(StandardCharsets.UTF_8))));
        this.key.ifPresent(key -> headers.put(key.header(), secrets.require(key.value().secret())));
        return Map.copyOf(headers);
    }
}
