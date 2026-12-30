package com.noleme.flow.connect.commons;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Asks a server, or an API, with what each request has to tell it.
 *
 * @param base without it, any address can be asked
 * @param isBaseSecret for a base that nobody should read in an error
 * @param headers sent with each request
 */
public record HttpSession(HttpClient client, Optional<URI> base, boolean isBaseSecret, Map<String, String> headers, Duration timeout) implements AutoCloseable
{
    public HttpSession(HttpClient client, Optional<URI> base, Map<String, String> headers, Duration timeout)
    {
        this(client, base, false, headers, timeout);
    }

    /**
     * @param path under the base address, or a whole address without one. Empty for the base itself. It may come from an answer: what leads out of the base is refused
     */
    public InputStream open(String path) throws Exception
    {
        return this.answer(path).body();
    }

    /** Same as {@link #open}, with the headers of the answer. Its body has to be closed. */
    public HttpResponse<InputStream> answer(String path) throws Exception
    {
        return FlowHttp.answer(this.client, this.get(path), HttpProperties.DEFAULT, this.isBaseSecret);
    }

    /**
     * Same as {@link #open}, for a request that sends something.
     *
     * @param headers of this request, on top of those of the session
     * @param body without anything in it, none is sent
     */
    public InputStream send(String method, String path, Map<String, String> headers, byte[] body) throws Exception
    {
        return FlowHttp.answer(this.client, this.request(method, path, headers, body), HttpProperties.DEFAULT, this.isBaseSecret).body();
    }

    HttpRequest get(String path) throws Exception
    {
        return this.request("GET", path, Map.of(), new byte[0]);
    }

    HttpRequest request(String method, String path, Map<String, String> headers, byte[] body) throws Exception
    {
        var address = this.base.isPresent() ? this.under(this.base.get(), path) : URI.create(path).normalize();
        if (address.getHost() == null)
            throw new IllegalArgumentException("'" + path + "' isn't a whole address, and the connection has no base");
        var request = HttpRequest.newBuilder(address).timeout(this.timeout).method(method, body.length == 0 ? BodyPublishers.noBody() : BodyPublishers.ofByteArray(body));
        this.headers.forEach(request::setHeader);
        headers.forEach(request::setHeader);
        return request.build();
    }

    private URI under(URI base, String path) throws Exception
    {
        /* A webhook is an address of its own: a / after it would make another one */
        if (path.isEmpty())
            return base;
        try {
            return FlowHttp.within(base).transform(path);
        }
        catch (IOException | IllegalArgumentException e) {
            throw this.isBaseSecret ? new IOException(this.shown(path) + " isn't under the address of the connection") : e;
        }
    }

    /** As an error may tell it: what a server gives as its next page often has the whole address. */
    public String shown(String path)
    {
        return this.isBaseSecret ? "a path" : "'" + path + "'";
    }

    /** Whoever closes it is done: nothing is worth waiting for. */
    @Override
    public void close()
    {
        this.client.shutdownNow();
    }
}
