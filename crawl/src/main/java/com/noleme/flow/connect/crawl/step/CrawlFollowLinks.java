package com.noleme.flow.connect.crawl.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.crawl.CrawlLimits;
import com.noleme.flow.connect.crawl.CrawlProperties;
import com.noleme.flow.connect.crawl.FlowCrawl;
import com.noleme.flow.connect.crawl.WebPage;

import java.net.URI;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Streams the pages of a site by following links, from an address or a page. The nearest pages come first, and each comes once.
 */
public record CrawlFollowLinks<I>(
    @JsonUnwrapped CrawlLimits limits,
    @JsonPropertyDescription("Follows only the links whose address matches this regular expression, such as `/products/`") Optional<String> matching,
    @JsonUnwrapped CrawlProperties properties
) implements Transformer<I, Generator<WebPage>>
{
    public CrawlFollowLinks
    {
        try {
            matching.ifPresent(Pattern::compile);
        }
        catch (PatternSyntaxException e) {
            throw new IllegalArgumentException(matching.get() + " isn't a regular expression: " + e.getDescription(), e);
        }
    }

    @Override
    public Generator<WebPage> transform(I from) throws Exception
    {
        var pattern = this.matching.map(Pattern::compile);
        return FlowCrawl.<I>follow(this.properties, this.limits, address -> pattern.map(one -> one.matcher(address.toString()).find()).orElse(true)).transform(from);
    }
}
