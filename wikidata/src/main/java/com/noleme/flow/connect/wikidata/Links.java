package com.noleme.flow.connect.wikidata;

import com.noleme.flow.connect.wikidata.Term.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Follows a trail: see {@link FlowWikidata#links}.
 */
record Links(Wikidata wikidata, WikidataTrail trail)
{
    private static final Logger logger = LoggerFactory.getLogger(Links.class);

    List<Map<String, Object>> from(Collection<String> items) throws IOException, InterruptedException
    {
        var seen = new LinkedHashSet<>(items);
        var links = new LinkedHashSet<Link>();
        var next = List.copyOf(seen);
        for (int level = 0; level < this.trail.depth() && !next.isEmpty() && links.size() <= this.trail.most(); level++)
        {
            var found = this.linksOf(next);
            links.addAll(found);
            next = found.stream().map(link -> this.trail.backwards() ? link.from() : link.to()).filter(seen::add).toList();
        }
        if (links.size() > this.trail.most())
            logger.warn("There are more than {} links: the others are left out", this.trail.most());
        return this.named(links.stream().limit(this.trail.most()).toList());
    }

    /** One more than there can be, to know whether there are others. */
    private Set<Link> linksOf(List<String> items) throws IOException, InterruptedException
    {
        var links = new LinkedHashSet<Link>();
        for (var some : this.wikidata.batches(items))
        {
            if (links.size() <= this.trail.most())
                this.wikidata.ask(Sparql.links(some, this.trail.properties().orElse(List.of()), this.trail.backwards(), this.trail.most() + 1)).stream()
                    .flatMap(row -> row.get("from") instanceof Entity(var from) && row.get("link") instanceof Entity(var link) && row.get("to") instanceof Entity(var to) ? Stream.of(new Link(from, link, to)) : Stream.empty())
                    .forEach(links::add);
        }
        return links;
    }

    private List<Map<String, Object>> named(List<Link> links) throws IOException, InterruptedException
    {
        var images = this.trail.images() ? this.wikidata.images(links.stream().flatMap(link -> Stream.of(link.from(), link.to())).distinct().toList()) : Map.<String, String>of();
        var names = this.wikidata.names(links.stream().flatMap(link -> Stream.of(link.from(), link.link(), link.to())).distinct().toList());
        return links.stream().map(link -> {
            var row = new LinkedHashMap<String, Object>();
            row.put("from", link.from());
            row.put("from_name", names.get(link.from()));
            row.put("link", link.link());
            row.put("link_name", names.get(link.link()));
            row.put("to", link.to());
            row.put("to_name", names.get(link.to()));
            if (this.trail.images())
            {
                row.put("from_image", images.get(link.from()));
                row.put("to_image", images.get(link.to()));
            }
            return (Map<String, Object>) row;
        }).toList();
    }

    private record Link(String from, String link, String to) {}
}
