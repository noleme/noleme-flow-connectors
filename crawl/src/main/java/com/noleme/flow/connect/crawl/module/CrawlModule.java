package com.noleme.flow.connect.crawl.module;

import com.noleme.flow.connect.crawl.step.CrawlExtractItem;
import com.noleme.flow.connect.crawl.step.CrawlFollowLinks;
import com.noleme.flow.connect.crawl.step.CrawlParsePage;
import com.noleme.flow.connect.crawl.step.CrawlReadPage;
import com.noleme.flow.connect.crawl.step.CrawlStreamItems;
import com.noleme.flow.connect.crawl.step.CrawlStreamLinks;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;

/**
 * Pages of a site, and what is in them.
 */
public record CrawlModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "crawl");
    }

    @Override
    public String description()
    {
        return "Follows the links of a website, and extracts data from its pages.\n\nIt reads a site one page at a time, and only what its `robots.txt` allows. Use it on sites that let you copy their content.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M12 8.5a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7zM9 10L4 7V3M15 10l5-3V3M9 14l-5 3v4M15 14l5 3v4M8.5 12H3M15.5 12H21"));
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        return List.of(
            NodeType.of("follow", "Streams the pages of a site by following links, from an address or a page. The nearest pages come first, and each comes once. Pages that are too slow are skipped", CrawlFollowLinks.class),
            NodeType.of("page", "Reads the page at an address. Fails if it is too slow", CrawlReadPage.class),
            NodeType.of("parse", "Reads content as an HTML page or an XML document", CrawlParsePage.class),
            NodeType.of("links", "Streams the addresses that a page links to, each once", CrawlStreamLinks.class),
            NodeType.of("extract", "Extracts fields from a page or an XML document, along with its address", CrawlExtractItem.class),
            NodeType.of("extract-each", "Streams the items of a page or an XML document, such as the products of a list, each with its fields", CrawlStreamItems.class)
        );
    }
}
