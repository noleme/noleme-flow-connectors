package com.noleme.flow.connect.wikidata;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Limits;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

/**
 * Where Wikidata answers, who asks, and how much at once. {@link #DEFAULT} is for Wikidata itself, in English.
 */
public record WikidataProperties(
    @JsonPropertyDescription("The language of names and descriptions, such as `fr`. Those that don't exist in it are in English") String language,
    @JsonPropertyDescription("The name that requests give for their sender. By default, it leads to the GitHub repository of this library. If you use Wikidata a lot, set the name of your application and a way to contact you, as in `my-app/1.0 (https://example.org)`") String agent,
    @JsonPropertyDescription("The address that answers queries in SPARQL") URI queries,
    @JsonPropertyDescription("The address that finds items by their name") URI search,
    @JsonPropertyDescription("The time limit for an answer. Wikidata itself stops a query after 60 seconds") Duration timeout,
    @JsonPropertyDescription("How many times to ask before giving up, when Wikidata is too busy to answer") @Limits(min = 1) int attempts,
    @JsonPropertyDescription("The pause before asking again, when Wikidata doesn't say how long to wait") Duration pause,
    @JsonPropertyDescription("The longest pause to accept, when Wikidata says how long to wait") Duration longestPause,
    @JsonPropertyDescription("How many items to ask about in one query. Lower it if queries take too long") @Limits(min = 1) int itemsPerQuery,
    @JsonPropertyDescription("How many matches to compare when searching for an item. Wikidata returns 50 at most") @Limits(min = 1, max = 50) int matches,
    @JsonPropertyDescription("The largest answer to accept, in bytes") @Limits(min = 1) int largestAnswer,
    @JsonPropertyDescription("The width of pictures, in pixels") @Limits(min = 1) int imageWidth,
    @JsonPropertyDescription("How much to show of the reason when Wikidata refuses a query, in characters") @Limits(min = 1) int longestReason
)
{
    public static final WikidataProperties DEFAULT = new WikidataProperties(
        "en",
        "noleme-flow (https://github.com/noleme/noleme-flow-connectors)",
        URI.create("https://query-next.wikidata.org/sparql"),
        URI.create("https://www.wikidata.org/w/api.php"),
        Duration.ofSeconds(65),
        4,
        Duration.ofSeconds(5),
        Duration.ofMinutes(1),
        1_000,
        50,
        50_000_000,
        120,
        300
    );

    public WikidataProperties
    {
        if (!language.matches("[a-z]{2,3}(-[a-z0-9]+)*"))
            throw new IllegalArgumentException(language + " isn't the code of a language, such as en or pt-br");
        if (agent.isBlank())
            throw new IllegalArgumentException("agent can't be empty: Wikidata refuses those that don't tell who they are");
        if (!timeout.isPositive())
            throw new IllegalArgumentException("timeout has to be more than nothing");
        if (pause.isNegative() || longestPause.isNegative())
            throw new IllegalArgumentException("a pause can't be negative");
        if (Stream.of(attempts, itemsPerQuery, matches, largestAnswer, imageWidth, longestReason).anyMatch(number -> number < 1))
            throw new IllegalArgumentException("attempts, itemsPerQuery, matches, largestAnswer, imageWidth and longestReason are 1 or more");
    }

    /**
     * The usual ones, for another application.
     *
     * @param agent its name, and a way to contact you: {@code my-app/1.0 (https://example.org)}
     */
    public static WikidataProperties of(String language, String agent)
    {
        return new WikidataProperties(
            language, agent, DEFAULT.queries, DEFAULT.search, DEFAULT.timeout, DEFAULT.attempts, DEFAULT.pause, DEFAULT.longestPause,
            DEFAULT.itemsPerQuery, DEFAULT.matches, DEFAULT.largestAnswer, DEFAULT.imageWidth, DEFAULT.longestReason
        );
    }

    /** @param secrets none is needed: anyone can ask */
    public Wikidata open(SecretResolver secrets)
    {
        return new Wikidata(this);
    }

    /** The ones that a name can be in, the best first. Many names are only in {@code mul}, which stands for any language. */
    List<String> languages()
    {
        return Stream.of(this.language, "mul", "en").distinct().toList();
    }
}
