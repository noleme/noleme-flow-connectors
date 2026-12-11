package com.noleme.flow.connect.commons;

import com.noleme.flow.actor.transformer.Transformer;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

/**
 * HTTP requests. Any status but a 2xx fails, with an {@link HttpStatusException}.
 * <p>
 * The client is given: a flow shares it between its requests, as each client has threads and connections of its own.
 */
public final class FlowHttp
{
    private static final int EXCERPT = 500;

    private FlowHttp() {}

    /**
     * Opens what a URI gives: {@code uri.open(FlowHttp.get(client))}.
     */
    public static Transformer<URI, InputStream> get(HttpClient client)
    {
        var send = send(client);
        return uri -> send.transform(HttpRequest.newBuilder(uri).build());
    }

    /**
     * Reads what a URI gives, for small contents: there is nothing to close.
     */
    public static Transformer<URI, byte[]> getBytes(HttpClient client)
    {
        var get = get(client);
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
        return request -> {
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() / 100 == 2)
                return response.body();
            throw new HttpStatusException(request.method(), request.uri(), response.statusCode(), excerpt(response.body()));
        };
    }

    /* The status matters more than what comes with it, which may be cut */
    private static String excerpt(InputStream response)
    {
        try (response) {
            return new String(response.readNBytes(EXCERPT), StandardCharsets.UTF_8);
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
