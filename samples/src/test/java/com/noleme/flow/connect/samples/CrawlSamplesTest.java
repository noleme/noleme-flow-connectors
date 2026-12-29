package com.noleme.flow.connect.samples;

import com.noleme.flow.connect.support.FakeWeb;
import com.noleme.flow.connect.support.Runner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrawlSamplesTest
{
    private final HttpClient client = HttpClient.newHttpClient();
    private FakeWeb web;
    @TempDir
    private Path dir;

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
    }

    @AfterEach
    void stop()
    {
        this.web.close();
        this.client.close();
    }

    @ParameterizedTest @EnumSource
    void products(Runner runner) throws Exception
    {
        this.web.put("/", "<a href='/products/a'>A</a><a href='/products/b'>B</a><a href='/about'>About</a>");
        this.web.put("/products/a", "<div class=product><i class=sku>A-1</i><b class=price>9.90</b><img src='a.jpg'></div>");
        this.web.put("/products/b", "<p>Sold out");
        var written = CrawlSamples.products(this.web.uri("/"), this.dir.resolve("products.json"));
        assertEquals("[{\"address\":\"%s\",\"sku\":\"A-1\",\"price\":\"9.90\",\"photo\":\"%s\"}]".formatted(this.web.uri("/products/a"), this.web.uri("/products/a.jpg")), Files.readString(runner.run(written).get(written)));
        assertTrue(this.web.requests().stream().noneMatch(request -> request.uri().equals("/about")));
    }

    @ParameterizedTest @EnumSource
    void titles(Runner runner) throws Exception
    {
        var feed = this.web.put("/feed", "<rss><channel><title>News</title><item><title>One</title></item><item><title>Two</title></item></channel></rss>");
        var titles = CrawlSamples.titles(this.client, feed);
        assertEquals(List.of("One", "Two"), runner.run(titles).get(titles));
    }
}
