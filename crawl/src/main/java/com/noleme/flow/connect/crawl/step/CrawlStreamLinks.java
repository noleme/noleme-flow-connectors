package com.noleme.flow.connect.crawl.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.crawl.FlowCrawl;
import com.noleme.flow.connect.crawl.WebPage;

import java.net.URI;
import java.util.List;

/**
 * Streams the addresses that a page links to, each once.
 */
public final class CrawlStreamLinks implements Transformer<WebPage, Generator<String>>
{
    private final Transformer<WebPage, List<URI>> all;
    private final Links links;

    public enum Links { ALL, SAME_SITE, OTHER_SITES }

    public CrawlStreamLinks(
        @JsonPropertyDescription("A CSS selector for the elements with links, such as `nav a[href]` or `img[src]`") @JsonProperty(defaultValue = "a[href]") String select,
        @JsonPropertyDescription("Which links to keep, by where they lead") @JsonProperty(defaultValue = "ALL") Links links
    )
    {
        this.all = FlowCrawl.links(select);
        this.links = links;
    }

    @Override
    public Generator<String> transform(WebPage page) throws Exception
    {
        return new IterableGenerator<>(this.all.transform(page).stream()
            .filter(address -> switch (this.links) {
                case ALL -> true;
                case SAME_SITE -> isSameSite(page, address);
                case OTHER_SITES -> !isSameSite(page, address);
            })
            .map(URI::toString)
            .distinct()
            .toList()
        );
    }

    private static boolean isSameSite(WebPage page, URI address)
    {
        return address.getRawAuthority().equalsIgnoreCase(String.valueOf(URI.create(page.address()).getRawAuthority()));
    }
}
