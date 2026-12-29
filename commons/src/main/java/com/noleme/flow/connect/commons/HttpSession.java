package com.noleme.flow.connect.commons;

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
 * @param headers sent with each request
 */
public record HttpSession(HttpClient client, Optional<URI> base, Map<String, String> headers, Duration timeout) implements AutoCloseable
{
    /**
     * @param path under the base address, or a whole address without one. It may come from an answer: what leads out of the base is refused
     */
    public InputStream open(String path) throws Exception
    {
        return this.answer(path).body();
    }

    /** Same as {@link #open}, with the headers of the answer. Its body has to be closed. */
    public HttpResponse<InputStream> answer(String path) throws Exception
    {
        return FlowHttp.answer(this.client, this.get(path), HttpProperties.DEFAULT);
    }

    /**
     * Same as {@link #open}, for a request that sends something.
     *
     * @param headers of this request, on top of those of the session
     * @param body without anything in it, none is sent
     */
    public InputStream send(String method, String path, Map<String, String> headers, byte[] body) throws Exception
    {
        return FlowHttp.send(this.client).transform(this.request(method, path, headers, body));
    }

    HttpRequest get(String path) throws Exception
    {
        return this.request("GET", path, Map.of(), new byte[0]);
    }

    HttpRequest request(String method, String path, Map<String, String> headers, byte[] body) throws Exception
    {
        var address = this.base.isPresent() ? FlowHttp.within(this.base.get()).transform(path) : URI.create(path).normalize();
        if (address.getHost() == null)
            throw new IllegalArgumentException(path + " isn't a whole address, and the connection has no base");
        var request = HttpRequest.newBuilder(address).timeout(this.timeout).method(method, body.length == 0 ? BodyPublishers.noBody() : BodyPublishers.ofByteArray(body));
        this.headers.forEach(request::setHeader);
        headers.forEach(request::setHeader);
        return request.build();
    }

    /** Whoever closes it is done: nothing is worth waiting for. */
    @Override
    public void close()
    {
        this.client.shutdownNow();
    }
}
