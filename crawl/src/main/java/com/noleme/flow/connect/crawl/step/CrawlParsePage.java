package com.noleme.flow.connect.crawl.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.crawl.FlowCrawl;
import com.noleme.flow.connect.crawl.PageFormat;
import com.noleme.flow.connect.crawl.WebPage;

import java.io.InputStream;
import java.net.URI;
import java.util.Optional;

/**
 * Reads content as an HTML page or an XML document.
 */
public record CrawlParsePage(
    @JsonProperty(defaultValue = "HTML") PageFormat as,
    @JsonPropertyDescription("The address of the page, used to complete relative links") Optional<URI> address
) implements Transformer<InputStream, WebPage>
{
    @Override
    public WebPage transform(InputStream content) throws Exception
    {
        return FlowCrawl.parse(this.as, this.address).transform(content);
    }
}
