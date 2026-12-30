package com.noleme.flow.connect.commons.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.connect.commons.FlowHttp.HttpStatusException;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.internal.Filled;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.InputsOf;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.slice.Slice;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Asks an API that answers in JSON for its pages by their number, until one has no items or isn't there, and streams them: each is the list of its items.
 */
public final class HttpCountPages extends Slice<Void, FlowOut<List<JsonNode>>>
{
    private final HttpSession api;
    private final String path;
    private final Optional<String> items;
    private final int first;
    private final int step;

    public HttpCountPages(HttpSession api, String path, Optional<String> items, int first, int step)
    {
        this(api, path, items, first, step, Map.of());
    }

    /** @param inputs what the path names as {@code ${key}} */
    @JsonCreator
    public HttpCountPages(
        HttpSession api,
        @JsonPropertyDescription("The path of a page. `{}` is replaced with its number, as in `orders?page={}&size=100`") String path,
        @JsonPropertyDescription(JsonPages.ITEMS) Optional<String> items,
        @JsonPropertyDescription("The number of the first page. Use `0` for an API that counts items instead of pages, as in `orders?offset={}&limit=100`") @JsonProperty(defaultValue = "1") @Limits(min = 0) int first,
        @JsonPropertyDescription("For an API that counts items, the size of a page, such as `100`. If the server gives fewer, the next page starts after the ones it gave") @JsonProperty(defaultValue = "1") @Limits(min = 1) int step,
        @InputsOf("path") Map<String, Object> inputs
    )
    {
        super("count pages");
        if (!path.contains("{}"))
            throw new IllegalArgumentException("path needs a {} where the number of the page goes, as in orders?page={}");
        this.api = api;
        this.path = Filled.withInputs(path, inputs);
        this.items = items;
        this.first = first;
        this.step = step;
    }

    @Override
    protected FlowOut<List<JsonNode>> define(Void none)
    {
        return Flow.stream(Pages::new).name("each page");
    }

    private final class Pages implements Generator<List<JsonNode>>
    {
        private long number = HttpCountPages.this.first;
        private List<JsonNode> last = List.of();

        @Override
        public Next<List<JsonNode>> next() throws Exception
        {
            var items = this.read();
            if (items.isEmpty())
                return Next.end();
            /* An API that ignores the number would be asked forever */
            if (items.equals(this.last))
                throw new IllegalStateException("page " + this.number + " has the same items as the one before: is " + HttpCountPages.this.path + " how this API takes the number of a page?");
            /* A server may give fewer items than it's asked for: what it left out comes next */
            this.number += HttpCountPages.this.step == 1 ? 1 : items.size();
            this.last = items;
            return Next.item(items);
        }

        private List<JsonNode> read() throws Exception
        {
            try (var answer = HttpCountPages.this.api.open(new Filled(HttpCountPages.this.path).asPath(this.number))) {
                return JsonPages.items(Items.EXACT.readTree(answer), HttpCountPages.this.items);
            }
            catch (HttpStatusException e) {
                /* How some APIs say that there are no more pages. For the first one, it's a wrong path */
                if (e.status() == 404 && !this.last.isEmpty())
                    return List.of();
                throw e;
            }
        }
    }
}
