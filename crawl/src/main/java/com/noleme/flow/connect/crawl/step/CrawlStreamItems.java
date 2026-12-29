package com.noleme.flow.connect.crawl.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.crawl.CrawlField;
import com.noleme.flow.connect.crawl.FlowCrawl;
import com.noleme.flow.connect.crawl.WebPage;

import java.util.List;
import java.util.Map;

/**
 * Streams the items of a page or an XML document, such as the products of a list, each with its fields.
 */
public final class CrawlStreamItems implements Transformer<WebPage, Generator<Map<String, Object>>>
{
    private final Transformer<WebPage, List<Map<String, Object>>> extract;

    public CrawlStreamItems(
        @JsonPropertyDescription("A CSS selector for the elements to extract, such as `li.product`. Each one becomes an item") String each,
        @JsonPropertyDescription("The fields to extract from each element") List<CrawlField> fields
    )
    {
        this.extract = FlowCrawl.extractEach(each, fields);
    }

    @Override
    public Generator<Map<String, Object>> transform(WebPage page) throws Exception
    {
        return new IterableGenerator<>(this.extract.transform(page));
    }
}
