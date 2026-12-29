package com.noleme.flow.connect.commons.slice;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.commons.generator.PageGenerator;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.slice.Slice;
import tools.jackson.databind.JsonNode;

import java.util.Optional;

/**
 * Follows the pages of an API that answers in JSON, where each has the path of the next one, and streams their items.
 */
public final class HttpFollowPages extends Slice<Void, FlowOut<JsonNode>>
{
    private final HttpSession api;
    private final String path;
    private final String items;
    private final String next;

    public HttpFollowPages(
        HttpSession api,
        @JsonPropertyDescription("The path of the first page") String path,
        @JsonPropertyDescription("The field with the items of a page") String items,
        @JsonPropertyDescription("The field with the path of the next page. When it's missing, the page is the last one") String next
    )
    {
        super("follow pages");
        this.api = api;
        this.path = path;
        this.items = items;
        this.next = next;
    }

    @Override
    protected FlowOut<JsonNode> define(Void none)
    {
        return Flow
            .stream(() -> new PageGenerator<>(this.path, this::read, page -> Optional.ofNullable(page.path(this.next).stringValue(null)))).name("each page")
            .stream(page -> new IterableGenerator<>(page.path(this.items)))
        ;
    }

    private JsonNode read(String path) throws Exception
    {
        try (var answer = this.api.open(path)) {
            return Items.EXACT.readTree(answer);
        }
    }
}
