package com.noleme.flow.connect.crawl;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.connect.crawl.Site.Answer.Found;
import com.noleme.flow.connect.crawl.Site.Answer.Moved;
import com.noleme.flow.connect.crawl.Site.Answer.Nothing;
import com.noleme.flow.connect.crawl.Site.Answer.Silence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Streams the pages of a site, from one to those that it links to, and so on: the nearest ones first, and each one once.
 */
final class Crawl implements Generator<WebPage>
{
    private final CrawlLimits limits;
    private final CrawlProperties properties;
    private final Predicate<URI> follows;
    /* That of the first page, which may have moved */
    private Site site;
    private final Deque<Place> places = new ArrayDeque<>();
    private final Set<URI> seen = new HashSet<>();
    private int found = 0;
    /* Since the last page that was found */
    private int silences = 0;

    private static final Logger logger = LoggerFactory.getLogger(Crawl.class);

    /** @param follows which links count, among those that stay in the site */
    Crawl(URI from, CrawlProperties properties, CrawlLimits limits, Predicate<URI> follows)
    {
        this.limits = limits;
        this.properties = properties;
        this.follows = follows;
        this.site = new Site(from, properties);
        this.add(from, 0);
    }

    @Override
    public Next<WebPage> next() throws Exception
    {
        while (this.found < this.limits.pages() && !this.places.isEmpty())
        {
            var place = this.places.remove();
            switch (this.site.read(place.address(), place.depth())) {
                case Found(var page) -> {
                    this.found++;
                    this.silences = 0;
                    if (place.depth() < this.limits.depth())
                        links(page, "a[href]").filter(this.site::has).filter(this.follows).forEach(link -> this.add(link, place.depth() + 1));
                    return Next.item(page);
                }
                case Moved(var to) when this.site.has(to) || this.moves(place, to) -> {
                    /* First: it's as near as the page that was asked for */
                    if (this.seen.add(withoutPlace(to)))
                        this.places.addFirst(new Place(withoutPlace(to), place.depth()));
                }
                case Moved(var to) -> this.leaveOut(place, "it leads out of the site, to " + to);
                case Nothing(var reason) -> this.leaveOut(place, reason);
                case Silence(var reason) -> {
                    if (++this.silences == this.limits.failures())
                        throw new IOException("The crawl stops: " + this.silences + " pages in a row can't be read, after " + this.found + " that could. The last one is " + place.address() + ": " + reason);
                    this.leaveOut(place, reason);
                }
            }
        }
        if (!this.places.isEmpty())
            logger.warn("The crawl stops at {} pages: at least {} others were left", this.found, this.places.size());
        return Next.end();
    }

    /** To https, or to another name: the first page tells where the site is. */
    private boolean moves(Place place, URI to)
    {
        if (place.depth() > 0 || this.found > 0 || to.getHost() == null)
            return false;
        this.site = new Site(to, this.properties);
        return true;
    }

    /** A page that is missing, or too slow, isn't worth stopping for, unless there is no other. */
    private void leaveOut(Place place, String reason)
    {
        if (this.found == 0 && this.places.isEmpty())
            throw new IllegalArgumentException(place.address() + " can't be read: " + reason);
        logger.info("{} is left out: {}", place.address(), reason);
    }

    private void add(URI address, int depth)
    {
        if (this.seen.add(withoutPlace(address)))
            this.places.add(new Place(withoutPlace(address), depth));
    }

    /** Where the links of a page lead, in the order of the page. What isn't an address of the web is left out. */
    static Stream<URI> links(WebPage page, String select)
    {
        return page.document().select(select).stream()
            .map(link -> link.absUrl(link.hasAttr("href") ? "href" : "src"))
            .filter(address -> address.startsWith("http://") || address.startsWith("https://"))
            .<URI>mapMulti((address, all) -> {
                try {
                    all.accept(withoutPlace(new URI(address)));
                }
                catch (URISyntaxException _) {
                    logger.info("{} links to something that isn't an address: {}", page.address(), address);
                }
            })
            .filter(address -> address.getHost() != null)
        ;
    }

    /** One that leads to a place in a page leads to that page. */
    private static URI withoutPlace(URI address)
    {
        var text = address.normalize().toString();
        int at = text.indexOf('#');
        return URI.create(at < 0 ? text : text.substring(0, at));
    }

    private record Place(URI address, int depth) {}
}
