package com.noleme.flow.connect.samples;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.FlowHttp;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.crawl.CrawlField;
import com.noleme.flow.connect.crawl.CrawlLimits;
import com.noleme.flow.connect.crawl.CrawlProperties;
import com.noleme.flow.connect.crawl.FlowCrawl;
import com.noleme.flow.connect.crawl.PageFormat;
import com.noleme.flow.io.output.Recipient;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class CrawlSamples
{
    private CrawlSamples() {}

    /**
     * The products of a shop, from the page of each.
     */
    static Recipient<Path> products(URI shop, Path target)
    {
        var fields = List.of(
            CrawlField.of("sku", ".product .sku").whichIsRequired(),
            CrawlField.of("price", ".product .price"),
            CrawlField.of("photo", ".product img").from("src")
        );
        return Flow.from(() -> shop)
            .stream(FlowCrawl.follow(CrawlProperties.of("price-watch/1.0"), new CrawlLimits(2, 100, 5), link -> link.getPath().startsWith("/products/")))
            .pipe(FlowCrawl.extract(fields)) // a page without a sku stops here
            .accumulate(List::copyOf)
            .pipe(FlowJson.write())
            .join(Flow.from(() -> target), FlowFile.write())
            .collect()
        ;
    }

    /**
     * The titles of an RSS feed, which a server gives.
     */
    static Recipient<List<Object>> titles(HttpClient client, URI feed)
    {
        return Flow.from(() -> feed)
            .open(FlowHttp.get(client))
            .pipe(FlowCrawl.parse(PageFormat.XML, Optional.of(feed)))
            .pipe(FlowCrawl.extractEach("item", List.of(CrawlField.of("title", "title"))))
            .stream(IterableGenerator<Map<String, Object>>::new)
            .pipe(item -> item.get("title"))
            .accumulate(List::copyOf)
            .collect()
        ;
    }
}
