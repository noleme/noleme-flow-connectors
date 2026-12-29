package com.noleme.flow.connect.commons;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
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
        return FlowHttp.send(this.client).transform(this.get(path));
    }

    HttpRequest get(String path) throws Exception
    {
        var address = this.base.isPresent() ? FlowHttp.within(this.base.get()).transform(path) : URI.create(path).normalize();
        if (address.getHost() == null)
            throw new IllegalArgumentException(path + " isn't a whole address, and the connection has no base");
        var request = HttpRequest.newBuilder(address).timeout(this.timeout);
        this.headers.forEach(request::header);
        return request.build();
    }

    /** Whoever closes it is done: nothing is worth waiting for. */
    @Override
    public void close()
    {
        this.client.shutdownNow();
    }
}
