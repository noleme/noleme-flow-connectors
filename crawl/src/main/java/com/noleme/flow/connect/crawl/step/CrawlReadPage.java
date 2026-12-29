package com.noleme.flow.connect.crawl.step;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.crawl.CrawlProperties;
import com.noleme.flow.connect.crawl.FlowCrawl;
import com.noleme.flow.connect.crawl.WebPage;

/**
 * Reads the page at an address. It asks each site for its rules once.
 */
public final class CrawlReadPage<I> implements Transformer<I, WebPage>
{
    private final Transformer<I, WebPage> read;

    public CrawlReadPage(@JsonUnwrapped CrawlProperties properties)
    {
        this.read = FlowCrawl.read(properties);
    }

    @Override
    public WebPage transform(I from) throws Exception
    {
        return this.read.transform(from);
    }
}
