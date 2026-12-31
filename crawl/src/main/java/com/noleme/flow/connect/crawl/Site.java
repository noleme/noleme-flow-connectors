package com.noleme.flow.connect.crawl;

import com.noleme.flow.connect.commons.internal.Causes;
import org.jsoup.Jsoup;
import org.jsoup.parser.Parser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * A site that is read at the pace it can take: one page at a time, with a pause between two, and only what its robots.txt allows.
 */
final class Site
{
    private final URI address;
    private final CrawlProperties properties;
    /* Read before the first page */
    private Robots robots;
    private long next = System.nanoTime();
    /* When the time of the page that was asked for is over */
    private long end;

    private static final HttpClient CLIENT = HttpClient.newBuilder().followRedirects(Redirect.NEVER).build();

    /** @param address of any of its pages */
    Site(URI address, CrawlProperties properties)
    {
        this.address = address.resolve("/");
        this.properties = properties;
    }

    /** @param given an address, or a page, for its own */
    static URI address(Object given)
    {
        var written = switch (given) {
            case String text -> text;
            case URI address -> address.toString();
            case WebPage page -> page.address();
            default -> throw new IllegalArgumentException("it takes an address or a page, but got a " + given.getClass().getSimpleName());
        };
        var address = URI.create(written.strip()).normalize();
        if (!List.of("http", "https").contains(String.valueOf(address.getScheme())) || address.getHost() == null)
            throw new IllegalArgumentException(written + " isn't a whole address, which starts with http:// or https://");
        return address.getPath().isEmpty() ? address.resolve("/") : address;
    }

    boolean has(URI address)
    {
        return this.address.getScheme().equals(address.getScheme()) && this.address.getRawAuthority().equalsIgnoreCase(address.getRawAuthority());
    }

    /**
     * It waits for its turn. A redirection isn't followed: it could lead anywhere.
     *
     * @throws IOException if what the site allows can't be read
     */
    synchronized Answer read(URI address, int depth) throws IOException, InterruptedException
    {
        if (this.robots == null)
            this.robots = this.properties.robots() ? this.robots() : Robots.NONE;
        if (!this.robots.allows(address.getRawPath() + (address.getRawQuery() == null ? "" : "?" + address.getRawQuery())))
            return new Answer.Nothing("the robots.txt of the site asks not to");
        try {
            return this.page(address, depth);
        }
        catch (IOException e) {
            /* The JDK's client can be the first to stop waiting. Its timeout is then under other exceptions, if the page has started to come */
            var isLate = Causes.find(e, HttpTimeoutException.class).isPresent();
            return new Answer.Silence(isLate ? "it takes more than " + this.properties.timeout().toMillis() / 1000. + " s" : "the site doesn't answer: " + e);
        }
    }

    private Answer page(URI address, int depth) throws IOException, InterruptedException
    {
        var answer = this.ask(address);
        try (var body = answer.body()) {
            int status = answer.statusCode();
            var location = answer.headers().firstValue("Location");
            if (status >= 300 && status < 400 && location.isPresent())
                return moved(address, location.get());
            if (status != 200)
                return new Answer.Nothing("the server answers " + status);
            var type = answer.headers().firstValue("Content-Type").orElse("text/html").toLowerCase(Locale.ROOT);
            if (!type.contains("html") && !type.contains("xml"))
                return new Answer.Nothing("it's " + type);
            byte[] bytes = this.read(body);
            /* Its last byte is one too many */
            if (bytes.length > this.properties.largestPage())
                return new Answer.Nothing("it's larger than " + this.properties.largestPage() + " bytes");
            return new Answer.Found(parse(new ByteArrayInputStream(bytes), charset(type), address.toString(), depth, type.contains("html") ? PageFormat.HTML : PageFormat.XML));
        }
    }

    /**
     * The time limit of a request only covers its headers up to Java 25: closing the page is what stops waiting for the rest.
     *
     * @return one byte too many if the page is larger than it can be
     */
    private byte[] read(InputStream page) throws IOException
    {
        var late = CompletableFuture.runAsync(() -> close(page), CompletableFuture.delayedExecutor(this.end - System.nanoTime(), TimeUnit.NANOSECONDS));
        try {
            byte[] bytes = page.readNBytes(this.properties.largestPage() + 1);
            if (this.isLate())
                throw new HttpTimeoutException("the page isn't whole");
            return bytes;
        }
        catch (IOException e) {
            throw this.isLate() ? new HttpTimeoutException("the page isn't whole") : e;
        }
        finally {
            late.cancel(false);
        }
    }

    private boolean isLate()
    {
        return System.nanoTime() >= this.end;
    }

    private static void close(InputStream page)
    {
        try {
            page.close();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Answer moved(URI from, String to)
    {
        try {
            return new Answer.Moved(from.resolve(to));
        }
        catch (IllegalArgumentException _) {
            return new Answer.Nothing("it redirects to something that isn't an address: " + to);
        }
    }

    /** @param charset without it, what the document tells */
    static WebPage parse(InputStream content, Optional<String> charset, String address, int depth, PageFormat format) throws IOException
    {
        return new WebPage(address, depth, Jsoup.parse(content, charset.orElse(null), address, format == PageFormat.XML ? Parser.xmlParser() : Parser.htmlParser()));
    }

    private HttpResponse<InputStream> ask(URI address) throws IOException, InterruptedException
    {
        Thread.sleep(Duration.ofNanos(Math.max(0, this.next - System.nanoTime())));
        this.end = System.nanoTime() + this.properties.timeout().toNanos();
        try {
            return CLIENT.send(HttpRequest.newBuilder(address).timeout(this.properties.timeout()).header("User-Agent", this.properties.agent()).build(), BodyHandlers.ofInputStream());
        }
        finally {
            var asked = this.robots == null ? this.properties.pause() : this.robots.pause().filter(pause -> pause.compareTo(this.properties.pause()) > 0).orElse(this.properties.pause());
            this.next = System.nanoTime() + asked.toNanos();
        }
    }

    /** A site without one asks for nothing. One that can't tell what it asks isn't read. */
    private Robots robots() throws IOException, InterruptedException
    {
        var answer = this.ask(this.address.resolve("/robots.txt"));
        try (var body = answer.body()) {
            if (answer.statusCode() >= 500)
                throw new IOException("the robots.txt of " + this.address + " can't be read: the server answers " + answer.statusCode());
            return answer.statusCode() == 200 ? Robots.of(new String(this.read(body), StandardCharsets.UTF_8), this.properties.agent()) : Robots.NONE;
        }
    }

    private static Optional<String> charset(String type)
    {
        int at = type.indexOf("charset=");
        return at < 0 ? Optional.empty() : Optional.of(type.substring(at + 8).split(";")[0].replace("\"", "").strip()).filter(Site::isCharset);
    }

    private static boolean isCharset(String name)
    {
        try {
            return Charset.isSupported(name);
        }
        catch (IllegalArgumentException _) {
            return false;
        }
    }

    sealed interface Answer
    {
        record Found(WebPage page) implements Answer {}
        record Moved(URI to) implements Answer {}
        /** There is nothing to read there, and why. */
        record Nothing(String reason) implements Answer {}
        /** The site didn't give it, or not in time: it may be down. */
        record Silence(String reason) implements Answer {}
    }
}
