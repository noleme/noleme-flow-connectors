package com.noleme.flow.connect.crawl;

import com.noleme.flow.Flow;
import com.noleme.flow.compiler.RunException;
import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.FakeWeb.Request;
import com.noleme.flow.connect.support.Runner;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowCrawlTest
{
    private static final CrawlProperties PROPERTIES = asked(true, Duration.ofSeconds(5));
    private static final List<CrawlField> TITLE = List.of(field("title", "title"));

    private FakeWeb web;

    @BeforeEach
    void start() throws IOException
    {
        this.web = new FakeWeb();
    }

    @AfterEach
    void stop()
    {
        this.web.close();
    }

    @ParameterizedTest @EnumSource
    void theNearestPagesComeFirst(Runner runner) throws Exception
    {
        this.site();
        assertEquals(List.of("Home", "A", "B", "New", "Deep"), this.titles(runner, this.web.uri("/docs/"), 2, 50, _ -> true));
        assertEquals(List.of("/robots.txt", "/docs/", "/docs/a", "/docs/b?x=1&y=2", "/admin", "/docs/gone", "/docs/old", "/docs/new", "/docs/bad%00link", "/docs/deep"), this.asked());
    }

    @Test
    void aCrawlHasItsLimits() throws Exception
    {
        this.site();
        assertEquals(List.of("Home", "A"), this.titles(Runner.SERIAL, this.web.uri("/docs/"), 2, 2, _ -> true));
        assertEquals(List.of("Home"), this.titles(Runner.SERIAL, this.web.uri("/docs/").toString(), 0, 50, _ -> true));
        assertEquals(List.of("Home", "B"), this.titles(Runner.SERIAL, this.web.uri("/docs/"), 2, 50, address -> address.toString().contains("/b")));
        assertEquals(List.of("Home", "A"), this.titles(Runner.SERIAL, FlowCrawl.read(PROPERTIES).transform(this.web.uri("/docs/")), 1, 2, _ -> true));
    }

    @ParameterizedTest @ValueSource(strings = {"/docs/secret", "/docs/nope"})
    void aFirstPageThatIsMissingOrRefusedFails(String path)
    {
        this.site();
        assertThrows(RunException.class, () -> this.titles(Runner.SERIAL, this.web.uri(path), 1, 50, _ -> true));
    }

    @Test
    void theRulesOfASiteCanBeLeftAside() throws Exception
    {
        this.site();
        var page = FlowCrawl.read(asked(false, Duration.ofSeconds(5))).transform(this.web.uri("/docs/secret"));
        assertEquals("Secret", page.title());
        assertEquals(List.of("/docs/secret"), this.asked());
        assertEquals("tests", this.web.requests().getFirst().headers().get("User-agent").getFirst());
    }

    @Test
    void itTakesAnAddressOrAPage()
    {
        var read = FlowCrawl.read(PROPERTIES);
        assertEquals("it takes an address or a page, but got a MapN", assertThrows(IllegalArgumentException.class, () -> read.transform(Map.of())).getMessage());
        assertThrows(IllegalArgumentException.class, () -> read.transform("localhost/docs"));
    }

    @Test
    void theLinksOfAPage() throws Exception
    {
        this.site();
        var page = FlowCrawl.read(PROPERTIES).transform(this.web.uri("/docs/"));
        assertTrue(FlowCrawl.links("a[href]").transform(page).contains(URI.create("https://elsewhere.example/")));
        assertEquals(List.of(this.web.uri("/docs/logo.png")), FlowCrawl.links("img[src]").transform(page));
        assertThrows(IllegalArgumentException.class, () -> FlowCrawl.links("a["));
    }

    /* The first letters come at once: the time is for the whole page. A site that stops answering isn't one that was read */
    @Test
    void aPageThatIsTooSlowIsLeftOut() throws Exception
    {
        this.web.put("/", html("<title>Home</title><a href='slow'>S</a><a href='fast'>F</a>"));
        this.web.put("/fast", html("<title>Fast</title>"));
        this.web.put("/down", html("<a href='slow1'/><a href='slow2'/><a href='slow3'/><a href='slow4'/><a href='slow5'/><a href='fast'/>"));
        for (var path : List.of("/slow", "/slow1", "/slow2", "/slow3", "/slow4", "/slow5"))
            this.web.put(path, FlowCrawlTest::slow);
        var properties = asked(true, Duration.ofMillis(200));

        assertEquals(List.of("Home", "Fast"), titles(Runner.SERIAL, properties, this.web.uri("/"), 1, 50, _ -> true));
        var down = assertThrows(RunException.class, () -> titles(Runner.SERIAL, properties, this.web.uri("/down"), 1, 50, _ -> true)).getCause().getMessage();
        assertTrue(down.startsWith("The crawl stops: 5 pages in a row can't be read, after 1 that could. The last one is ") && down.endsWith("/slow5: it takes more than 0.2 s"), down);
        var alone = assertThrows(IOException.class, () -> FlowCrawl.read(properties).transform(this.web.uri("/slow"))).getMessage();
        assertTrue(alone.endsWith("/slow can't be read: it takes more than 0.2 s"), alone);
    }

    @Test
    void aPageThatIsCutIsNotAShortOne()
    {
        this.web.put("/cut", FakeWeb.cut(200, "<title>Half"));
        var why = assertThrows(IOException.class, () -> FlowCrawl.read(PROPERTIES).transform(this.web.uri("/cut"))).getMessage();
        assertTrue(why.contains("/cut can't be read: the site doesn't answer: "), why);
    }

    @Test
    void itemsAreTakenFromAnXmlDocument() throws Exception
    {
        var feed = parsed("""
            <?xml version="1.0"?><!DOCTYPE feed [<!ENTITY leak SYSTEM "file:///etc/hosts">]>
            <feed xmlns:dc="urn:dc"><item id="1"><title>One</title><dc:date>2026-12-26</dc:date><tag>a</tag><tag>b</tag></item><item id="2"><title>&leak;</title></item></feed>
            """);
        var id = new CrawlField("id", Optional.empty(), Optional.of("id"), false, false);
        var tags = new CrawlField("tags", Optional.of("tag"), Optional.empty(), true, false);
        /* Nothing is read for an entity of the document */
        assertEquals("[{id=1, title=One, day=2026-12-26, tags=[a, b]}, {id=2, title=&leak;, day=null, tags=[]}]",
            FlowCrawl.extractEach("item", List.of(id, field("title", "title"), field("day", "dc|date"), tags)).transform(feed).toString());

        var required = new CrawlField("day", Optional.of("dc|date"), Optional.empty(), false, true);
        assertEquals(1, FlowCrawl.extractEach("item", List.of(required)).transform(feed).size());
        assertThrows(IllegalArgumentException.class, () -> FlowCrawl.extractEach("item[", TITLE));
    }

    @ParameterizedTest @EnumSource
    void aPageWithoutWhatIsRequiredIsInterrupted(Runner runner) throws Exception
    {
        this.site();
        var price = new CrawlField("price", Optional.of(".price"), Optional.empty(), false, true);
        var none = Flow.from(() -> this.web.uri("/docs/"))
            .stream(FlowCrawl.follow(PROPERTIES, new CrawlLimits(1, 3, 1), _ -> true))
            .pipe(FlowCrawl.extract(List.of(price)))
            .accumulate(List::copyOf)
            .collect();
        assertEquals(List.of(), List.copyOf(runner.run(none).get(none)));
    }

    private static CrawlProperties asked(boolean robots, Duration timeout)
    {
        var usual = CrawlProperties.DEFAULT;
        return new CrawlProperties(Duration.ofMillis(1), "tests", robots, timeout, usual.redirections(), usual.largestPage());
    }

    private void site()
    {
        this.web.put("/robots.txt", "User-agent: *\nDisallow: /docs/secret");
        this.web.put("/docs/", html("""
            <title>Home</title><a href="a">A</a> <a href="a#part">A again</a> <a href="b?x=1&amp;y=2">B</a> <a href="secret">S</a> <a href="/admin">Out</a>
            <a href="https://elsewhere.example/">Else</a> <a href="mailto:me@site.example">Me</a> <a href="gone">Gone</a> <a href="old">Old</a> <a href="bad%00link">Bad</a> <img src="logo.png">"""));
        this.web.put("/docs/a", html("<title>A</title><a href='.'>Home</a><a href='deep'>Deep</a>"));
        this.web.put("/docs/b?x=1&y=2", html("<title>B</title>"));
        this.web.put("/docs/new", html("<title>New</title>"));
        this.web.put("/docs/deep", html("<title>Deep</title><a href='deeper'>Deeper</a>"));
        this.web.put("/docs/secret", html("<title>Secret</title>"));
        this.web.put("/docs/old", exchange -> {
            exchange.getResponseHeaders().add("Location", "new");
            exchange.sendResponseHeaders(302, -1);
        });
    }

    private List<String> asked()
    {
        return this.web.requests().stream().map(Request::uri).toList();
    }

    private List<String> titles(Runner runner, Object from, int depth, int pages, Predicate<URI> follows) throws RunException
    {
        return titles(runner, PROPERTIES, from, depth, pages, follows);
    }

    private static List<String> titles(Runner runner, CrawlProperties properties, Object from, int depth, int pages, Predicate<URI> follows) throws RunException
    {
        var titles = Flow.from(() -> from)
            .stream(FlowCrawl.follow(properties, new CrawlLimits(depth, pages, CrawlLimits.DEFAULT.failures()), follows))
            .pipe(WebPage::title)
            .accumulate(List::copyOf)
            .collect();
        return List.copyOf(runner.run(titles).get(titles));
    }

    private static CrawlField field(String name, String select)
    {
        return new CrawlField(name, Optional.of(select), Optional.empty(), false, false);
    }

    private static WebPage parsed(String xml) throws Exception
    {
        return FlowCrawl.parse(PageFormat.XML, Optional.empty()).transform(new ByteArrayInputStream(xml.getBytes()));
    }

    private static HttpHandler html(String page)
    {
        return exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            FakeWeb.page(200, page).handle(exchange);
        };
    }

    private static void slow(HttpExchange exchange) throws IOException
    {
        exchange.getResponseHeaders().add("Content-Type", "text/html");
        exchange.sendResponseHeaders(200, 0);
        exchange.getResponseBody().write("<title>Slow</title>".getBytes());
        exchange.getResponseBody().flush();
        LockSupport.parkNanos(Duration.ofSeconds(2).toNanos());
    }
}
