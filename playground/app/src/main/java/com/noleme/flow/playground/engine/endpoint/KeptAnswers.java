package com.noleme.flow.playground.engine.endpoint;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.noleme.flow.playground.engine.endpoint.Endpoints.Answered;
import com.noleme.flow.playground.engine.flow.Flows.Stamp;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/**
 * The answers of the flows whose endpoint keeps them, in the memory of this server. The same calls at the same time wait for a single run,
 * and one that gave no answer isn't kept.
 */
final class KeptAnswers
{
    private final AsyncCache<Asked, Made> answers;

    /** What an answer is for. Nothing has to forget the answers of a flow that is saved, or whose endpoint is set again: no call asks for them anymore. */
    record Asked(Endpoint endpoint, Stamp stamp, ObjectNode given)
    {
        /** About how many bytes it takes: a caller chooses what it gives, so it counts as much as the answer. */
        private long size()
        {
            return 500 + 100L * this.stamp.usable().size() + 2L * this.given.toString().length();
        }
    }

    private record Made(Answered answered, Instant at) {}

    /** @param maxBytes of all of them. Those that are asked for the least go first */
    KeptAnswers(long maxBytes)
    {
        this.answers = Caffeine.newBuilder()
            .maximumWeight(maxBytes)
            .weigher((Asked asked, Made made) -> (int) Math.min(Integer.MAX_VALUE, asked.size() + 2L * made.answered().text().map(String::length).orElse(0)))
            .expireAfter(Expiry.<Asked, Made>creating((asked, _) -> Duration.ofSeconds(asked.endpoint().cacheSeconds().orElseThrow())))
            .buildAsync()
        ;
    }

    /**
     * @param run called if there is no answer yet
     * @return with its age, unless it was just made for this call
     */
    Answered of(Asked asked, Supplier<Answered> run)
    {
        var mine = new CompletableFuture<Made>();
        var first = this.answers.asMap().putIfAbsent(asked, mine);
        if (first != null)
            return repeated(first);
        try {
            var answered = run.get();
            mine.complete(new Made(answered, Instant.now()));
            return answered;
        }
        catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        }
    }

    private static Answered repeated(CompletableFuture<Made> first)
    {
        try {
            var made = first.join();
            return made.answered().aged(Duration.between(made.at(), Instant.now()));
        }
        catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause)
                throw cause;
            throw e;
        }
    }
}
