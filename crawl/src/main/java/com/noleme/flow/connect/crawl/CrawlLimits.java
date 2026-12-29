package com.noleme.flow.connect.crawl;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.settings.Limits;

/**
 * Where a crawl stops.
 */
public record CrawlLimits(
    @JsonPropertyDescription("How many links to follow from the start page. `0` reads only that page") @Limits(min = 0, max = 20) int depth,
    @JsonPropertyDescription("The maximum number of pages to read") @Limits(min = 1, max = 10_000) int pages,
    @JsonPropertyDescription("How many pages in a row can be too slow or fail before the crawl stops, as the site may be down") @Limits(min = 1) int failures
)
{
    public static final CrawlLimits DEFAULT = new CrawlLimits(2, 50, 5);

    public CrawlLimits
    {
        if (depth < 0)
            throw new IllegalArgumentException("depth can't be negative");
        if (pages < 1 || failures < 1)
            throw new IllegalArgumentException("pages and failures are 1 or more");
    }
}
