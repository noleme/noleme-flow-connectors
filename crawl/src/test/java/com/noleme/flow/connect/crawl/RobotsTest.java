package com.noleme.flow.connect.crawl;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RobotsTest
{
    private static final String TEXT = """
        # for all
        User-agent: *
        Disallow: /private   # nothing to see
        Allow: /private/open
        Disallow: /*.pdf$
        Disallow: /search*sort=
        Crawl-delay: 1.5

        User-agent: other
        User-agent: Mine
        Disallow: /
        Allow: /$

        Sitemap: https://site.example/sitemap.xml
        """;

    @Test
    void theLongestRuleCounts()
    {
        var robots = Robots.of(TEXT, "someone");
        assertEquals(Optional.of(Duration.ofMillis(1500)), robots.pause());
        assertTrue(robots.allows("/"));
        assertFalse(robots.allows("/private/a"));
        assertTrue(robots.allows("/private/open/a"));
        assertFalse(robots.allows("/docs/a.pdf"));
        assertTrue(robots.allows("/docs/a.pdf?page=1"));
        assertFalse(robots.allows("/search?q=a&sort=b"));
        assertTrue(robots.allows("/search?q=a"));
    }

    @Test
    void aCrawlerHasItsOwnRules()
    {
        var robots = Robots.of(TEXT, "mine");
        assertEquals(Optional.empty(), robots.pause());
        assertTrue(robots.allows("/"));
        assertFalse(robots.allows("/docs"));
    }

    @Test
    void whatIsNotOneAsksForNothing()
    {
        assertEquals(Robots.NONE, Robots.of("<!DOCTYPE html>\n<p>Disallow: /</p>\nDisallow: /", "mine"));
        assertEquals(Robots.NONE, Robots.of("User-agent: *\nDisallow:\nCrawl-delay: soon", "mine"));
    }

    @Test
    void aRuleCannotTakeForever()
    {
        var robots = Robots.of("User-agent: *\nDisallow: /" + "*a".repeat(5_000) + "b$", "mine");
        assertTimeout(Duration.ofSeconds(2), () -> assertTrue(robots.allows("/" + "a".repeat(8_000))));
    }
}
