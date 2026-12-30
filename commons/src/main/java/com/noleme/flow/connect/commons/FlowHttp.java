package com.noleme.flow.connect.commons;

import com.noleme.flow.actor.transformer.Transformer;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * HTTP requests. Any status but a 2xx fails, with an {@link HttpStatusException}.
 * <p>
 * The client is given: a flow shares it between its requests, as each client has threads and connections of its own.
 */
public final class FlowHttp
{
    private FlowHttp() {}

    /**
     * Opens what a URI gives: {@code uri.open(FlowHttp.get(client))}.
     */
    public static Transformer<URI, InputStream> get(HttpClient client)
    {
        return get(client, HttpProperties.DEFAULT);
    }

    /** Same as {@link #get(HttpClient)}, with properties of your own. */
    public static Transformer<URI, InputStream> get(HttpClient client, HttpProperties properties)
    {
        var send = send(client, properties);
        return uri -> send.transform(HttpRequest.newBuilder(uri).timeout(properties.timeout()).build());
    }

    /**
     * Reads what a URI gives, for small contents: there is nothing to close.
     */
    public static Transformer<URI, byte[]> getBytes(HttpClient client)
    {
        return getBytes(client, HttpProperties.DEFAULT);
    }

    /** Same as {@link #getBytes(HttpClient)}, with properties of your own. */
    public static Transformer<URI, byte[]> getBytes(HttpClient client, HttpProperties properties)
    {
        var get = get(client, properties);
        return uri -> {
            try (var body = get.transform(uri)) {
                return body.readAllBytes();
            }
        };
    }

    /**
     * Sends a request and opens its response: for headers, a timeout, or another method than {@code GET}.
     */
    public static Transformer<HttpRequest, InputStream> send(HttpClient client)
    {
        return send(client, HttpProperties.DEFAULT);
    }

    /** Same as {@link #send(HttpClient)}, with properties of your own. */
    public static Transformer<HttpRequest, InputStream> send(HttpClient client, HttpProperties properties)
    {
        return request -> answer(client, request, properties, false).body();
    }

    /**
     * With its headers. Its body has to be closed.
     *
     * @param isSecret whether a failure keeps the address for itself, apart from its server
     */
    static HttpResponse<InputStream> answer(HttpClient client, HttpRequest request, HttpProperties properties, boolean isSecret) throws IOException, InterruptedException
    {
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() / 100 == 2)
            return response;
        throw new HttpStatusException(request.method(), isSecret ? request.uri().resolve("/") : request.uri(), response.statusCode(), excerpt(response.body(), properties.longestReason()));
    }

    /**
     * Resolves an address under another one: a path, or a link that an answer gives. One that leads out of it, such as
     * {@code ../admin} or that of another server, fails: a request often has a token with it.
     */
    public static Transformer<String, URI> within(URI base)
    {
        /* Otherwise what is under it takes the place of its last part */
        var root = base.getPath().endsWith("/") ? base : URI.create(base + "/");
        return link -> {
            var address = root.resolve(link).normalize();
            if (!isUnder(root, address))
                throw new IOException("'" + link + "' isn't under " + root);
            return address;
        };
    }

    /* What is encoded counts too: a server may read %2e%2e as .. */
    private static boolean isUnder(URI root, URI address)
    {
        try {
            return Objects.equals(root.getScheme(), address.getScheme())
                && Objects.equals(root.getRawAuthority(), address.getRawAuthority())
                && Path.of(address.getPath()).normalize().startsWith(Path.of(root.getPath()).normalize())
            ;
        }
        catch (InvalidPathException _) {
            return false;
        }
    }

    /* The status matters more than what comes with it, which may be cut */
    private static String excerpt(InputStream response, int longest)
    {
        try (response) {
            return new String(response.readNBytes(longest), StandardCharsets.UTF_8);
        }
        catch (IOException e) {
            return "(" + e + ")";
        }
    }

    /**
     * A response that isn't a success. Its message leaves out what often holds credentials in a URI: its query, and the user
     * before the host.
     */
    public static final class HttpStatusException extends IOException
    {
        private final int status;

        HttpStatusException(String method, URI uri, int status, String excerpt)
        {
            super(method + " " + uri.getScheme() + "://" + uri.getRawAuthority().replaceFirst(".*@", "") + uri.getRawPath() + " returned " + status + ": " + excerpt);
            this.status = status;
        }

        public int status()
        {
            return this.status;
        }
    }
}
