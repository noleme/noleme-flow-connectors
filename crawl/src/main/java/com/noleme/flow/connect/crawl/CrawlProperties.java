package com.noleme.flow.connect.crawl;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.settings.Limits;

import java.time.Duration;

/**
 * How the pages of a site are read: {@link #DEFAULT} spares the site, and follows what it asks for.
 */
public record CrawlProperties(
    @JsonPropertyDescription("The pause between two pages. The site can ask for a longer one") Duration pause,
    @JsonPropertyDescription("The user agent sent to the site") String agent,
    @JsonPropertyDescription("Respects the site's `robots.txt`") boolean robots,
    @JsonPropertyDescription("The time limit for a page, from the connection to its last byte") Duration timeout,
    @JsonPropertyDescription("How many redirections to follow before giving up on a page") @Limits(min = 0) int redirections,
    @JsonPropertyDescription("The largest page to read, in bytes. Larger ones are left out") @Limits(min = 1) int largestPage
)
{
    public static final CrawlProperties DEFAULT = new CrawlProperties(Duration.ofMillis(200), "noleme-flow", true, Duration.ofSeconds(30), 5, 10_000_000);

    public CrawlProperties
    {
        if (pause.isNegative())
            throw new IllegalArgumentException("pause can't be negative");
        if (!timeout.isPositive())
            throw new IllegalArgumentException("timeout has to be more than nothing");
        if (redirections < 0)
            throw new IllegalArgumentException("redirections can't be negative");
        if (largestPage < 1)
            throw new IllegalArgumentException("largestPage is 1 or more");
    }

    /** The usual ones, under the name of your application. */
    public static CrawlProperties of(String agent)
    {
        return new CrawlProperties(DEFAULT.pause, agent, DEFAULT.robots, DEFAULT.timeout, DEFAULT.redirections, DEFAULT.largestPage);
    }
}
