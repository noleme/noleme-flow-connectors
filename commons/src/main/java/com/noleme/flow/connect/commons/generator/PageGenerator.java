package com.noleme.flow.connect.commons.generator;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.transformer.Transformer;

import java.util.Optional;
import java.util.function.Function;

/**
 * Streams the pages of a source that gives them one at a time, each telling where the next one is: a paginated API.
 */
public final class PageGenerator<K, P> implements Generator<P>
{
    private final Transformer<K, P> fetch;
    private final Function<P, Optional<K>> following;
    /* Empty once the last page was read */
    private Optional<K> next;

    /**
     * @param first where the first page is
     * @param fetch reads a page
     * @param following where the page after this one is, or empty for the last one
     */
    public PageGenerator(K first, Transformer<K, P> fetch, Function<P, Optional<K>> following)
    {
        this.next = Optional.of(first);
        this.fetch = fetch;
        this.following = following;
    }

    @Override
    public Next<P> next() throws Exception
    {
        if (this.next.isEmpty())
            return Next.end();
        var page = this.fetch.transform(this.next.get());
        this.next = this.following.apply(page);
        return Next.item(page);
    }
}
