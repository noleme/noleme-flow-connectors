package com.noleme.flow.connect.wikidata;

import com.noleme.flow.connect.commons.internal.Causes;
import com.noleme.flow.connect.wikidata.Term.Entity;
import com.noleme.flow.connect.wikidata.Term.Text;
import com.noleme.flow.connect.wikidata.Term.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Gatherers;
import java.util.stream.Stream;

/**
 * Asks Wikidata. When it's too busy, it is asked again a few times, after the pause that it tells.
 */
public final class Wikidata implements AutoCloseable
{
    private final WikidataProperties properties;
    private final HttpClient client;

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final Pattern BUSY = Pattern.compile("(?i)too.busy|ratelimited|maxlag");

    private static final Logger logger = LoggerFactory.getLogger(Wikidata.class);

    /** Whoever opens one closes it. */
    public Wikidata(WikidataProperties properties)
    {
        this.properties = properties;
        this.client = HttpClient.newBuilder().connectTimeout(properties.timeout()).followRedirects(Redirect.NEVER).build();
    }

    /**
     * The rows that a query in SPARQL gives. One without a value for a variable doesn't have it.
     */
    public List<Map<String, Term>> ask(String query) throws IOException, InterruptedException
    {
        logger.debug("Asking Wikidata:\n{}", query);
        var request = this.request(this.properties.queries())
            .header("Accept", "application/sparql-results+json")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString("query=" + encoded(query)))
            .build();
        return this.send(request).path("results").path("bindings").valueStream().map(Terms::row).toList();
    }

    /**
     * The best matches for a name, or for the start of one, each with its {@code id}, {@code name} and {@code description}. Wikidata may put
     * a given name before the philosopher who had it: of the items, those that have that very name come first, and the best known before the others.
     */
    public List<Map<String, Object>> search(String name, Among among, int first) throws IOException, InterruptedException
    {
        return switch (among) {
            case PROPERTIES -> this.search(name, "property", first).map(Wikidata::told).toList();
            case ITEMS -> {
                var found = this.search(name, "item", this.properties.matches()).toList();
                var known = this.known(found.stream().map(one -> one.path("id").asString()).toList());
                yield found.stream()
                    .sorted(Comparator.comparing((JsonNode one) -> !this.isNamed(one.path("match"), name)).thenComparing(one -> -known.getOrDefault(one.path("id").asString(), 0L)))
                    .limit(first)
                    .map(Wikidata::told)
                    .toList();
            }
        };
    }

    private Stream<JsonNode> search(String name, String type, int most) throws IOException, InterruptedException
    {
        var language = this.properties.language();
        var address = URI.create(this.properties.search() + "?action=wbsearchentities&format=json&type=" + type + "&language=" + language + "&uselang=" + language + "&limit=" + most + "&search=" + encoded(name));
        var answer = this.send(this.request(address).build());
        /* It's a 200 all the same */
        if (answer.has("error"))
            throw new IllegalArgumentException("Wikidata can't search for " + name + ": " + answer.at("/error/info").asString());
        return answer.path("search").valueStream();
    }

    /** By the number of sites, such as the Wikipedia of each language, that have a page about them. */
    private Map<String, Long> known(List<String> ids) throws IOException, InterruptedException
    {
        if (ids.isEmpty())
            return Map.of();
        return this.ask(Sparql.known(ids)).stream()
            .flatMap(row -> row.get("item") instanceof Entity(var id) && row.get("known") instanceof Value(Long known) ? Stream.of(Map.entry(id, known)) : Stream.empty())
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, Math::max))
        ;
    }

    /** In a language that is asked for: java is also what Albanians call a week. */
    private boolean isNamed(JsonNode match, String name)
    {
        return this.properties.languages().contains(match.path("language").asString("")) && match.path("text").asString("").equalsIgnoreCase(name.strip());
    }

    private static Map<String, Object> told(JsonNode found)
    {
        var item = new LinkedHashMap<String, Object>();
        item.put("id", found.path("id").asString());
        item.put("name", found.path("label").asString(found.path("id").asString()));
        item.put("description", found.path("description").asString(null));
        return item;
    }

    /** A row for each item, in their order, with its {@code id}, {@code name}, {@code description} and the columns. One that is unknown is only an id. */
    public List<Map<String, Object>> describe(Collection<String> items, List<WikidataColumn> columns) throws IOException, InterruptedException
    {
        items.forEach(Sparql::requireItem);
        var values = new HashMap<Cell, List<Term>>();
        if (!columns.isEmpty())
        {
            for (var some : this.batches(items))
                this.ask(Sparql.values(some, columns)).forEach(row -> {
                    if (row.get("item") instanceof Entity(var item) && row.get("column") instanceof Value(Number column) && row.containsKey("value"))
                        values.computeIfAbsent(new Cell(item, column.intValue()), _ -> new ArrayList<>()).add(row.get("value"));
                });
        }
        var linked = values.values().stream().flatMap(List::stream).flatMap(term -> term instanceof Entity(var id) ? Stream.of(id) : Stream.empty());
        var names = this.names(Stream.concat(items.stream(), linked).distinct().toList());
        var descriptions = this.texts(items, "schema:description");
        return items.stream().distinct().map(item -> {
            var row = new LinkedHashMap<String, Object>();
            row.put("id", item);
            row.put("name", names.get(item));
            row.put("description", descriptions.get(item));
            for (int at = 0; at < columns.size(); at++)
            {
                /* An item with several values has them in any order: the same one has to be the first each time */
                var all = values.getOrDefault(new Cell(item, at), List.of()).stream().distinct().sorted(Terms.ORDER).map(term -> Terms.read(term, names)).toList();
                row.put(columns.get(at).name(), columns.get(at).all() ? all : all.isEmpty() ? null : all.getFirst());
            }
            return (Map<String, Object>) row;
        }).toList();
    }

    /** What items and properties are called, by id. One without a name goes by its id. */
    public Map<String, String> names(Collection<String> ids) throws IOException, InterruptedException
    {
        var names = this.texts(ids, "rdfs:label");
        return ids.stream().distinct().collect(Collectors.toMap(id -> id, id -> names.getOrDefault(id, id)));
    }

    /** The address of a small picture of each item that has one, by id. */
    public Map<String, String> images(Collection<String> ids) throws IOException, InterruptedException
    {
        var images = new HashMap<String, String>();
        for (var some : this.batches(ids))
            this.ask(Sparql.values(some, List.of(new WikidataColumn("image", Terms.IMAGE, false)))).forEach(row -> {
                /* One that has several gets the same one each time */
                if (row.get("item") instanceof Entity(var id) && row.get("value") instanceof Text(var address, _) && address.startsWith(Terms.COMMONS))
                    images.merge(id, "https" + address.substring("http".length()) + "?width=" + this.properties.imageWidth(), (one, other) -> one.compareTo(other) <= 0 ? one : other);
            });
        return images;
    }

    private Map<String, String> texts(Collection<String> ids, String predicate) throws IOException, InterruptedException
    {
        var languages = this.properties.languages();
        var best = new HashMap<String, Text>();
        for (var some : this.batches(ids))
            this.ask(Sparql.texts(some, predicate, languages)).forEach(row -> {
                if (row.get("item") instanceof Entity(var id) && row.get("text") instanceof Text text)
                    best.merge(id, text, (one, other) -> languages.indexOf(one.language()) <= languages.indexOf(other.language()) ? one : other);
            });
        return best.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, text -> text.getValue().text()));
    }

    /** As many as a query can be about. */
    List<List<String>> batches(Collection<String> ids)
    {
        return ids.stream().distinct().gather(Gatherers.windowFixed(this.properties.itemsPerQuery())).toList();
    }

    private HttpRequest.Builder request(URI address)
    {
        return HttpRequest.newBuilder(address).timeout(this.properties.timeout()).header("User-Agent", this.properties.agent());
    }

    private JsonNode send(HttpRequest request) throws IOException, InterruptedException
    {
        var answer = this.sendOnce(request);
        for (int attempt = 1; answer.isBusy() && attempt < this.properties.attempts(); attempt++)
        {
            logger.info("Wikidata is too busy, and is asked again in {} s", answer.pause().toSeconds());
            Thread.sleep(answer.pause());
            answer = this.sendOnce(request);
        }
        if (answer.status() != 200 || answer.content().isString())
            throw new IOException("Wikidata answers " + answer.status() + ": " + this.reasonOf(answer.content()));
        return answer.content();
    }

    private Answer sendOnce(HttpRequest request) throws IOException, InterruptedException
    {
        var answer = this.answerTo(request);
        var pause = answer.headers().firstValue("Retry-After").filter(seconds -> seconds.matches("\\d{1,9}")).map(Long::parseLong).map(Duration::ofSeconds).orElse(this.properties.pause());
        var longest = this.properties.longestPause();
        return new Answer(answer.statusCode(), read(answer.body()), pause.compareTo(longest) < 0 ? pause : longest);
    }

    /** The time limit of a request only covers its headers up to Java 25: this one is for the whole answer. After that, either can come first. */
    private HttpResponse<byte[]> answerTo(HttpRequest request) throws IOException, InterruptedException
    {
        var answer = this.client.sendAsync(request, BodyHandlers.limiting(BodyHandlers.ofByteArray(), this.properties.largestAnswer()));
        try {
            return answer.get(this.properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException _) {
            throw this.tooSlow();
        }
        catch (ExecutionException e) {
            /* It is under others once the answer has started to come */
            if (Causes.find(e, HttpTimeoutException.class).isPresent())
                throw this.tooSlow();
            throw new IOException("Wikidata can't be read, or answers with more than " + this.properties.largestAnswer() + " bytes: " + e.getCause().getMessage(), e.getCause());
        }
        finally {
            answer.cancel(true);
        }
    }

    private HttpTimeoutException tooSlow()
    {
        return new HttpTimeoutException("Wikidata takes more than " + this.properties.timeout().toMillis() / 1000. + " s to answer");
    }

    private static JsonNode read(byte[] body)
    {
        try {
            return JSON.readTree(body);
        }
        catch (JacksonException _) {
            return JsonNodeFactory.instance.stringNode(new String(body, StandardCharsets.UTF_8));
        }
    }

    /** The first line of what it tells. Version 2 of the service answers in JSON, and version 1 with a text. */
    private String reasonOf(JsonNode content)
    {
        var text = content.isString() ? content.asString() : content.path("message").asString(content.toString());
        var line = text.strip().lines().findFirst().orElse("no reason is given");
        int longest = this.properties.longestReason();
        return line.length() > longest ? line.substring(0, longest) + "…" : line;
    }

    private static String encoded(String text)
    {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    @Override
    public void close()
    {
        this.client.shutdownNow();
    }

    public enum Among { ITEMS, PROPERTIES }

    /** @param item that it is about */
    private record Cell(String item, int column) {}

    /**
     * @param content what it tells in JSON, or else its text
     * @param pause how long it asks to wait before the next question
     */
    private record Answer(int status, JsonNode content, Duration pause)
    {
        /** The search tells it in what is an answer like any other. */
        boolean isBusy()
        {
            return List.of(429, 503).contains(this.status) || BUSY.matcher(this.content.at("/error/code").asString("")).find();
        }
    }
}
