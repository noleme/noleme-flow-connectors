package com.noleme.flow.playground.api.access;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.api.access.FakeProvider.Someone;
import tools.jackson.databind.JsonNode;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.stream.Stream;

/** That of someone, with the page of the playground open. */
final class Browser implements AutoCloseable
{
    private final URI address;
    private final CookieManager cookies = new CookieManager();
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(this.cookies).build();

    private Browser(URI address)
    {
        this.address = address;
    }

    static Browser ofNobody(URI address)
    {
        return new Browser(address);
    }

    static Browser of(URI address, Someone someone) throws Exception
    {
        var browser = new Browser(address);
        browser.signIn(someone);
        return browser;
    }

    /** Goes to the provider, and comes back with who they are to the address that was asked for. */
    void signIn(Someone someone) throws Exception
    {
        var asked = FakeProvider.formOf(URI.create(locationOf(this.go("/flows?name=x"))).getRawQuery());
        var back = locationOf(this.go(asked.get("redirect_uri") + "?code=" + someone.code() + "&state=" + asked.get("state")));
        /* Quarkus takes the code out of the address first */
        while (!back.endsWith("/flows?name=x"))
            back = locationOf(this.go(back));
        this.go(back);
    }

    private static String locationOf(HttpResponse<String> answer)
    {
        return answer.headers().firstValue("Location").orElseThrow(() -> new AssertionError("It doesn't lead anywhere: " + answer.statusCode() + " " + answer.body()));
    }

    /** As when an address is typed. */
    HttpResponse<String> go(String address) throws Exception
    {
        return this.client.send(HttpRequest.newBuilder(this.address.resolve(address)).header("Accept", "text/html").build(), BodyHandlers.ofString());
    }

    /** As the script of the page does. */
    HttpResponse<String> ask(String method, String path, String body) throws Exception
    {
        var request = HttpRequest.newBuilder(this.address.resolve(path)).header("X-Requested-With", "JavaScript").header("Accept", "application/json, application/x-ndjson, text/event-stream").header("Content-Type", "application/json");
        return this.client.send(request.method(method, BodyPublishers.ofString(body)).build(), BodyHandlers.ofString());
    }

    JsonNode get(String method, String path, String body) throws Exception
    {
        var answer = this.ask(method, path, body);
        if (answer.statusCode() != 200)
            throw new AssertionError(method + " " + path + ": " + answer.statusCode() + " " + answer.body());
        return Formats.JSON.readTree(answer.body()).path("payload");
    }

    /** What comes, as it comes. */
    Stream<String> lines(String path) throws Exception
    {
        return this.client.send(HttpRequest.newBuilder(this.address.resolve(path)).header("X-Requested-With", "JavaScript").header("Accept", "application/x-ndjson").build(), BodyHandlers.ofLines()).body();
    }

    /** How long it keeps the session for, without a request. */
    Duration sessionLasts()
    {
        return Duration.ofSeconds(this.cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().startsWith("q_session")).mapToLong(HttpCookie::getMaxAge).min().orElseThrow());
    }

    @Override
    public void close()
    {
        this.client.shutdownNow();
    }
}
