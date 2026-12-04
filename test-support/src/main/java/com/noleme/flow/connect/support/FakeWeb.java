package com.noleme.flow.connect.support;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * A website in memory: a path that has no page answers with a 404.
 */
public final class FakeWeb implements AutoCloseable
{
    private final Map<String, HttpHandler> pages = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final HttpServer server;

    public record Request(String method, String uri, Map<String, List<String>> headers, String body) {}

    public FakeWeb() throws IOException
    {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        this.server.createContext("/", exchange -> {
            try (exchange) {
                var uri = exchange.getRequestURI().toString();
                this.requests.add(new Request(exchange.getRequestMethod(), uri, Map.copyOf(exchange.getRequestHeaders()), new String(exchange.getRequestBody().readAllBytes())));
                this.pages.getOrDefault(uri, page(404, "nothing here")).handle(exchange);
            }
        });
        this.server.start();
    }

    public URI put(String path, String content)
    {
        return this.put(path, content.getBytes());
    }

    public URI put(String path, byte[] content)
    {
        return this.put(path, page(200, content));
    }

    public URI put(String path, HttpHandler page)
    {
        this.pages.put(path, page);
        return this.uri(path);
    }

    public URI uri(String path)
    {
        return URI.create("http://127.0.0.1:" + this.port() + path);
    }

    public int port()
    {
        return this.server.getAddress().getPort();
    }

    public List<Request> requests()
    {
        return this.requests;
    }

    public static HttpHandler page(int status, String content)
    {
        return page(status, content.getBytes());
    }

    private static HttpHandler page(int status, byte[] body)
    {
        return exchange -> {
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
        };
    }

    /**
     * A response whose connection drops before its end.
     */
    public static HttpHandler cut(int status, String start)
    {
        return exchange -> {
            exchange.sendResponseHeaders(status, start.length() + 100);
            exchange.getResponseBody().write(start.getBytes());
            exchange.getResponseBody().flush();
        };
    }

    @Override
    public void close()
    {
        this.server.stop(0);
    }
}
