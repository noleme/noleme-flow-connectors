package com.noleme.flow.connect.commons.slice;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.generator.PageGenerator;
import com.noleme.flow.connect.commons.internal.Filled;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.InputsOf;
import com.noleme.flow.slice.Slice;
import tools.jackson.databind.JsonNode;

import java.io.InputStream;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Follows the pages of an API that answers in JSON, where each tells where the next one is, and streams them: each is the list of its items.
 */
public final class HttpFollowPages extends Slice<Void, FlowOut<List<JsonNode>>>
{
    /* As in <https://api.example.com/orders?page=2>; rel="next", <…>; rel="last" */
    private static final Pattern LINK = Pattern.compile("<([^>]*)>([^<]*)");
    private static final Pattern NEXT = Pattern.compile(";\\s*rel\\s*=\\s*(?:\"(?:[^\"]*\\s)?next[\\s\"]|next\\s*(?:[;,]|$))", Pattern.CASE_INSENSITIVE);

    private final HttpSession api;
    private final String path;
    private final Optional<String> items;
    private final Optional<String> next;
    private final Optional<String> nextPath;

    private record Page(List<JsonNode> items, Optional<String> next) {}

    public HttpFollowPages(HttpSession api, String path, Optional<String> items, Optional<String> next, Optional<String> nextPath)
    {
        this(api, path, items, next, nextPath, Map.of());
    }

    /** @param inputs what the path names as {@code ${key}} */
    @JsonCreator
    public HttpFollowPages(
        HttpSession api,
        @JsonPropertyDescription("The path of the first page") String path,
        @JsonPropertyDescription(JsonPages.ITEMS) Optional<String> items,
        @JsonPropertyDescription("The field that tells the next page, as in `next` or `paging.next`. When it's missing or empty, the page is the last one. By default, the `Link` header tells it, as with GitHub") Optional<String> next,
        @JsonPropertyDescription("The path of the next page, when `next` only has a cursor: `{}` is replaced with it, as in `orders?after={}`. By default, `next` has the path itself") Optional<String> nextPath,
        @InputsOf({"path", "nextPath"}) Map<String, Object> inputs
    )
    {
        super("follow pages");
        if (nextPath.isPresent() && (next.isEmpty() || !nextPath.get().contains("{}")))
            throw new IllegalArgumentException("nextPath needs next, for the field that has the cursor, and a {} where the cursor goes");
        this.api = api;
        this.path = Filled.withInputs(path, inputs);
        this.items = items;
        this.next = next;
        this.nextPath = nextPath.map(one -> Filled.withInputs(one, inputs));
    }

    @Override
    protected FlowOut<List<JsonNode>> define(Void none)
    {
        return Flow
            .stream(this::follow).name("each page")
            .pipe(Page::items).name("items")
        ;
    }

    private PageGenerator<String, Page> follow()
    {
        var known = new HashSet<String>();
        return new PageGenerator<>(this.path, path -> this.read(path, known), Page::next);
    }

    /** @param known the pages so far: one that comes back would do so forever */
    private Page read(String path, Set<String> known) throws Exception
    {
        known.add(path);
        var answer = this.api.answer(path);
        try (var body = answer.body()) {
            var content = Items.EXACT.readTree(body);
            var next = this.next.isEmpty() ? linked(answer) : this.toldBy(content);
            if (next.filter(known::contains).isPresent())
                throw new IllegalStateException("the page at " + this.api.shown(path) + " says that the next one is " + this.api.shown(next.get()) + ", which was read already");
            return new Page(JsonPages.items(content, this.items), next);
        }
    }

    private Optional<String> toldBy(JsonNode content)
    {
        return Items.field(content, this.next.get())
            /* Some have false on the last page */
            .filter(told -> !told.isBoolean())
            .map(JsonNode::asString)
            .filter(told -> !told.isBlank())
            .map(told -> this.nextPath.map(one -> new Filled(one).asPath(told)).orElse(told))
        ;
    }

    private static Optional<String> linked(HttpResponse<InputStream> answer)
    {
        return answer.headers().allValues("Link").stream()
            .flatMap(header -> LINK.matcher(header).results())
            .filter(link -> NEXT.matcher(link.group(2)).find())
            .map(link -> link.group(1).strip())
            /* URI.resolve would drop the end of the path for ?page=2 */
            .map(link -> answer.uri().resolve(link.startsWith("?") ? answer.uri().getRawPath() + link : link).toString())
            .findFirst()
        ;
    }
}
