package com.noleme.flow.connect.crawl.step;

import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.crawl.CrawlField;
import com.noleme.flow.connect.crawl.FlowCrawl;
import com.noleme.flow.connect.crawl.WebPage;

import java.util.List;
import java.util.Map;

/**
 * Extracts fields from a page or an XML document, along with its address. A page without a field that is required is skipped.
 */
public record CrawlExtractItem(List<CrawlField> fields) implements Transformer<WebPage, Map<String, Object>>
{
    public CrawlExtractItem
    {
        fields = List.copyOf(fields);
    }

    @Override
    public Map<String, Object> transform(WebPage page) throws Exception
    {
        return FlowCrawl.extract(this.fields).transform(page);
    }
}
