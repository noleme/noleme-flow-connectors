package com.noleme.flow.connect.crawl;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.interruption.InterruptionException;

import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The pages of websites, and what is in them. A site is read at the pace that it can take, and only where it allows it: see {@link CrawlProperties}.
 */
public final class FlowCrawl
{
    private FlowCrawl() {}

    /**
     * Streams the pages of a site by following links: {@code address.stream(FlowCrawl.follow(CrawlProperties.DEFAULT, CrawlLimits.DEFAULT, _ -> true))}. The nearest ones
     * come first, and each one comes once. A page that is missing or too slow is left out.
     *
     * @param follows which links count, among those that stay in the site
     * @param <I> an address, as a text or a {@code URI}, or a {@link WebPage} for its own
     */
    public static <I> Transformer<I, Generator<WebPage>> follow(CrawlProperties properties, CrawlLimits limits, Predicate<URI> follows)
    {
        return from -> new Crawl(Site.address(from), properties, limits, follows);
    }

    /**
     * Reads the page at an address. It fails if there is none, or if it's too slow. Each site is asked for its rules once.
     *
     * @param <I> as for {@link #follow}
     */
    public static <I> Transformer<I, WebPage> read(CrawlProperties properties)
    {
        return new PageReader<>(properties);
    }

    /**
     * Reads a content that comes from elsewhere, such as a file or a feed.
     *
     * @param address that of the page, for its links to be whole
     */
    public static Transformer<InputStream, WebPage> parse(PageFormat format, Optional<URI> address)
    {
        return content -> Site.parse(content, Optional.empty(), address.map(URI::toString).orElse(""), 0, format);
    }

    /**
     * Gives where the links of a page lead, in the order of the page. What isn't an address of the web is left out.
     *
     * @param select a CSS selector of the elements that have them, such as {@code a[href]} or {@code img[src]}
     */
    public static Transformer<WebPage, List<URI>> links(String select)
    {
        CrawlField.requireSelector(select);
        return page -> Crawl.links(page, select).toList();
    }

    /**
     * Gives the fields of a page, with its address as {@code address}. A page without a field that is required is interrupted.
     */
    public static Transformer<WebPage, Map<String, Object>> extract(List<CrawlField> fields)
    {
        var all = List.copyOf(fields);
        return page -> CrawlField.itemOf(page, page.document(), all).orElseThrow(InterruptionException::interrupt);
    }

    /**
     * Gives an item for each element of a page, such as the products of a list. Those without a field that is required are left out.
     *
     * @param each a CSS selector of the elements, such as {@code li.product}
     */
    public static Transformer<WebPage, List<Map<String, Object>>> extractEach(String each, List<CrawlField> fields)
    {
        CrawlField.requireSelector(each);
        var all = List.copyOf(fields);
        return page -> page.document().select(each).stream().flatMap(element -> CrawlField.itemOf(page, element, all).stream()).toList();
    }
}
