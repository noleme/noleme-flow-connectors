package com.noleme.flow.connect.crawl;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.crawl.Site.Answer.Found;
import com.noleme.flow.connect.crawl.Site.Answer.Moved;
import com.noleme.flow.connect.crawl.Site.Answer.Nothing;
import com.noleme.flow.connect.crawl.Site.Answer.Silence;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads the page at an address. It asks each site for its rules once.
 */
final class PageReader<I> implements Transformer<I, WebPage>
{
    private final CrawlProperties properties;
    private final Map<String, Site> sites = new ConcurrentHashMap<>();

    PageReader(CrawlProperties properties)
    {
        this.properties = properties;
    }

    @Override
    public WebPage transform(I from) throws Exception
    {
        var address = Site.address(from);
        for (int i = 0; i <= this.properties.redirections(); i++)
        {
            switch (this.siteOf(address).read(address, 0)) {
                case Found(var page) -> {
                    return page;
                }
                case Moved(var to) -> address = Site.address(to);
                case Nothing(var reason) -> throw new IllegalArgumentException(address + " can't be read: " + reason);
                case Silence(var reason) -> throw new IOException(address + " can't be read: " + reason);
            }
        }
        throw new IllegalArgumentException(from + " redirects more than " + this.properties.redirections() + " times");
    }

    private Site siteOf(URI address)
    {
        return this.sites.computeIfAbsent(address.getScheme() + "://" + address.getRawAuthority(), _ -> new Site(address, this.properties));
    }
}
