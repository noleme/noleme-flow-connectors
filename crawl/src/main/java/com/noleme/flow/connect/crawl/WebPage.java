package com.noleme.flow.connect.crawl;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jsoup.nodes.Document;

/**
 * An HTML page, or an XML document.
 *
 * @param depth how many links lead there from the first page of a crawl
 */
public record WebPage(String address, int depth, @JsonIgnore Document document)
{
    /** What a page is called, for someone to see. */
    @JsonProperty
    public String title()
    {
        return this.document.title();
    }

    /** The whole document would fill the logs, and what is told of a failure. */
    @Override
    public String toString()
    {
        return this.address;
    }
}
