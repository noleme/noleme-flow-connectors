package com.noleme.flow.connect.samples;

import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.noleme.flow.Flow;
import com.noleme.flow.FlowOut;
import com.noleme.flow.Watermarks;
import com.noleme.flow.Window;
import com.noleme.flow.connect.commons.FlowFile;
import com.noleme.flow.connect.commons.FlowGzip;
import com.noleme.flow.connect.commons.FlowHttp;
import com.noleme.flow.connect.commons.FlowJson;
import com.noleme.flow.connect.commons.FlowText;
import com.noleme.flow.connect.commons.PendingFile;
import com.noleme.flow.connect.commons.generator.BatchGenerator;
import com.noleme.flow.connect.commons.generator.IterableGenerator;
import com.noleme.flow.connect.commons.generator.PageGenerator;
import com.noleme.flow.io.output.Recipient;
import com.noleme.flow.node.Node;
import com.noleme.flow.slice.Slice;
import org.jsoup.Jsoup;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;

final class CommonsSamples
{
    private CommonsSamples() {}

    static Map<String, Long> totals(Collection<Order> orders)
    {
        return orders.stream().collect(Collectors.groupingBy(Order::customer, TreeMap::new, Collectors.summingLong(Order::amount)));
    }

    static Map<String, Long> merge(Collection<Map<String, Long>> totals)
    {
        return totals.stream()
            .flatMap(map -> map.entrySet().stream())
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, Long::sum, TreeMap::new))
        ;
    }

    /**
     * Totals per customer, from a gzipped JSON file to a JSON file.
     */
    static Recipient<Path> fileToFile(Path orders, Path totals)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .open(FlowGzip.decompress())
            .pipe(FlowJson.parse(Order[].class))
            .pipe(all -> totals(List.of(all)))
            .pipe(FlowJson.write())
            .join(Flow.from(() -> totals), FlowFile.write()) // the file appears once it is complete
            .collect()
        ;
    }

    /**
     * Counts the words of a text, line by line.
     */
    static Recipient<Map<String, Long>> wordCount(Path text)
    {
        return Flow.from(() -> text)
            .open(Files::newInputStream)
            .stream(FlowText.lines()).setMaxParallelism(8)
            .pipe(line -> Arrays.stream(line.toLowerCase().split("\\P{L}+"))
                .filter(word -> !word.isEmpty())
                .collect(Collectors.groupingBy(word -> word, Collectors.counting()))
            )
            .accumulate(CommonsSamples::merge)
            .collect()
        ;
    }

    /**
     * Totals per customer, reading one order at a time and handling eight at once.
     */
    static Recipient<Map<String, Long>> valueByValue(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowJson.values(Order.class)).setMaxParallelism(8) // an array, or one JSON value per line
            .interruptIf(order -> order.amount() == 0) // these go no further
            .accumulate(CommonsSamples::totals)
            .collect()
        ;
    }

    /**
     * All the files of a directory, at any depth, into one result.
     */
    static Recipient<Map<String, Long>> directory(Path directory)
    {
        return Flow.from(() -> directory)
            .pipe(FlowFile.list("**.json.gz"))
            .stream(IterableGenerator::new).setMaxParallelism(4)
            .open(Files::newInputStream) // each file is closed once its item is done
            .open(FlowGzip.decompress())
            .pipe(FlowJson.parse(Order[].class))
            .pipe(all -> totals(List.of(all)))
            .accumulate(CommonsSamples::merge)
            .collect()
        ;
    }

    /**
     * Converts each CSV of a directory into a JSON file.
     */
    static Recipient<Collection<Path>> convertEach(Path csvs, Path jsons)
    {
        /* Any Jackson format works: a reader tells the format and the type */
        ObjectReader csv = new CsvMapper().findAndRegisterModules()
            .readerFor(Order.class)
            .with(CsvSchema.emptySchema().withHeader())
        ;

        var files = Flow.from(() -> csvs)
            .pipe(FlowFile.list("*.csv"))
            .stream(IterableGenerator::new).setMaxParallelism(4)
        ;
        var targets = files.pipe(file -> jsons.resolve(file.getFileName().toString().replace(".csv", ".json")));

        return files
            .open(Files::newInputStream)
            .stream(FlowJson.<Order>values(csv)) // the rows of a file
            .accumulate() // back to the file
            .pipe(FlowJson.write())
            .join(targets, FlowFile.write())
            .accumulate()
            .collect()
        ;
    }

    /**
     * Filters a file into another one, gzipped, order by order.
     */
    static Recipient<Path> streamToFile(Path orders, Path large)
    {
        /* The run's own: the items of the stream all write to it */
        var file = Flow.open(() -> new PendingFile(large, GZIPOutputStream::new));

        var written = Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowJson.values(Order.class)).setMaxParallelism(8)
            .interruptIf(order -> order.amount() < 1_000)
            .pipe(order -> (order.id() + "," + order.amount()).getBytes(StandardCharsets.UTF_8))
            .join(file, (line, out) -> out.appendLine(line))
            .accumulate(Collection::size)
        ;

        /* If the run fails before this, the file is deleted, and the previous one stays */
        return file.waitFor(written).pipe(PendingFile::commit).collect();
    }

    /**
     * Reads a file with some bad lines: they go to another file, with the reason.
     */
    static Recipient<Map<String, Long>> refusedLines(Path orders, Path refused)
    {
        var parsed = Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowText.lines())
            .pipe(String::getBytes)
            .pipe(FlowJson.parseBytes(Order.class))
        ;

        var file = Flow.open(() -> new PendingFile(refused));
        var written = parsed.failures()
            .pipe(letter -> (new String(letter.value()) + "\n# " + letter.cause().getMessage()).getBytes())
            .join(file, (line, out) -> out.appendLine(line))
            .accumulate(Collection::size)
        ;
        file.waitFor(written).sink(PendingFile::commit); // empty if all the lines are right

        return parsed.accumulate(CommonsSamples::totals).collect();
    }

    record Page(List<Order> orders, Optional<URI> next) {}

    /**
     * Reads every page of a paginated API.
     */
    static Recipient<Map<String, Long>> paginatedApi(HttpClient client, URI first)
    {
        var get = FlowHttp.getBytes(client);
        var parse = FlowJson.parseBytes(Page.class);

        return Flow.stream(() -> new PageGenerator<>(first, uri -> parse.transform(get.transform(uri)), Page::next))
            .stream(page -> new IterableGenerator<>(page.orders())).setMaxParallelism(8)
            .accumulate(CommonsSamples::totals) // one per page
            .accumulate(CommonsSamples::merge)
            .collect()
        ;
    }

    /**
     * Downloads a list of files, four at a time, and skips the missing ones.
     */
    static Recipient<Collection<Path>> downloads(HttpClient client, List<URI> uris, Path directory)
    {
        var each = Flow.stream(() -> new IterableGenerator<>(uris)).setMaxParallelism(4);
        var targets = each.pipe(uri -> uri.getPath().substring(1)).pipe(FlowFile.within(directory)); // a name such as ../x is refused

        return each
            .open(FlowHttp.get(client)).nonFatal(letter -> System.err.println("skipped: " + letter.cause().getMessage()))
            .join(targets, FlowFile.writeStream()) // never held in memory
            .accumulate()
            .collect()
        ;
    }

    /**
     * Calls an API with a token that is given to each run.
     */
    static Recipient<Order[]> authenticated(HttpClient client, URI orders)
    {
        return Flow.<String>from("token") // given to each run: runtime.run(Input.of("token", …))
            .pipe(token -> HttpRequest.newBuilder(orders)
                .header("Authorization", "Bearer " + token)
                .timeout(Duration.ofSeconds(30))
                .build()
            )
            .open(FlowHttp.send(client))
            .pipe(FlowJson.parse(Order[].class))
            .collect()
        ;
    }

    /**
     * Follows a link that an API gave, unless it leads elsewhere.
     */
    static Recipient<Order> linked(HttpClient client, URI api, String link)
    {
        return Flow.from(() -> link)
            .pipe(FlowHttp.within(api)) // a path, or a whole address under that of the API
            .open(FlowHttp.get(client))
            .pipe(FlowJson.parse(Order.class))
            .collect()
        ;
    }

    record Rates(Map<String, Double> rates) {}

    /**
     * Applies rates that are read from a YAML file to each order.
     */
    static Recipient<Double> configured(Path configuration, Path orders)
    {
        ObjectReader yaml = new YAMLMapper().findAndRegisterModules().readerFor(Rates.class);

        var rates = Flow.from(() -> configuration)
            .open(Files::newInputStream)
            .pipe(FlowJson.<Rates>parse(yaml))
        ;
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowJson.values(Order.class))
            .join(rates, (order, config) -> order.amount() * config.rates().getOrDefault(order.customer(), 1.0))
            .accumulate(all -> all.stream().mapToDouble(Double::doubleValue).sum())
            .collect()
        ;
    }

    /**
     * It takes an open stream, and doesn't know where it comes from.
     */
    static final Slice<FlowOut<InputStream>, FlowOut<Map<String, Long>>> TOTALS = Slice.of("totals", in -> in
        .open(FlowGzip.decompress())
        .stream(FlowJson.values(Order.class))
        .accumulate(CommonsSamples::totals)
    );

    /**
     * One fragment, used on a file and on a URL, and the two results merged.
     */
    static Recipient<Map<String, Long>> shared(Path yesterday, HttpClient client, URI today)
    {
        var before = Flow.from(() -> yesterday).open(Files::newInputStream).pipe(TOTALS);
        var now = Flow.from(() -> today).open(FlowHttp.get(client)).pipe(TOTALS);

        return before
            .join(now, (a, b) -> merge(List.of(a, b)))
            .collect()
        ;
    }

    /**
     * Extracts the titles of web pages.
     */
    static Recipient<List<String>> webPages(HttpClient client, List<URI> pages)
    {
        return Flow.stream(() -> new IterableGenerator<>(pages)).setMaxParallelism(4)
            .open(FlowHttp.get(client))
            .pipe(html -> Jsoup.parse(html, null, "")) // jsoup itself
            .stream(page -> new IterableGenerator<>(page.select("h1, h2").eachText()))
            .accumulate()
            .accumulate(titles -> titles.stream().flatMap(Collection::stream).toList())
            .collect()
        ;
    }

    record Hour(Instant start, Map<String, Long> totals) {}

    /**
     * One file per hour, from orders that are slightly out of order.
     */
    static Node hourly(Path orders, Path directory)
    {
        var hours = Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowJson.values(Order.class))
            .timed(Order::at, Watermarks.bounded(Duration.ofMinutes(5))) // they may be 5 minutes out of order
            .accumulate(Window.tumbling(Duration.ofHours(1)), (start, inHour) -> new Hour(start, totals(inHour)))
        ;
        var targets = hours.pipe(hour -> directory.resolve(hour.start().toString().replace(":", "") + ".json"));

        return hours
            .pipe(Hour::totals)
            .pipe(FlowJson.write())
            .join(targets, FlowFile.write()) // one file per hour
        ;
    }

    /**
     * Sends the lines of a file to an API, a hundred per request.
     */
    static Recipient<Integer> batches(Path orders, HttpClient client, URI api)
    {
        var lines = FlowText.lines();

        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(in -> BatchGenerator.of(lines.transform(in), 100)).setMaxParallelism(2)
            .pipe(batch -> HttpRequest.newBuilder(api).POST(HttpRequest.BodyPublishers.ofString(String.join("\n", batch))).build())
            .open(FlowHttp.send(client))
            .pipe(InputStream::readAllBytes)
            .accumulate(Collection::size)
            .collect()
        ;
    }

    /**
     * The totals of a file that doesn't fit in memory: per 10,000 orders, then merged.
     */
    static Recipient<Map<String, Long>> largerThanMemory(Path orders)
    {
        var json = FlowJson.values(Order.class);

        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(in -> BatchGenerator.of(json.transform(in), 10_000)).setMaxParallelism(4)
            .pipe(CommonsSamples::totals) // an accumulation holds all that it is given: this leaves it one small map per batch
            .accumulate(CommonsSamples::merge)
            .collect()
        ;
    }

    /**
     * Leaves out the orders that are gone (404), and fails on any other error.
     */
    static Recipient<Collection<Order>> goneOnly(HttpClient client, List<URI> orders)
    {
        return Flow.stream(() -> new IterableGenerator<>(orders)).setMaxParallelism(4)
            .open(FlowHttp.get(client)).onError(
                failure -> failure instanceof FlowHttp.HttpStatusException response && response.status() == 404,
                gone -> gone.sink(letter -> System.err.println("this order is gone: " + letter.value()))
            ) // anything else fails the run
            .pipe(FlowJson.parse(Order.class))
            .accumulate()
            .collect()
        ;
    }

    /**
     * The totals of a large file, on several cores: chunks of lines, each parsed and added up by a worker.
     */
    static Recipient<Map<String, Long>> largeFile(Path orders)
    {
        return Flow.from(() -> orders)
            .open(Files::newInputStream)
            .stream(FlowText.chunks()).setMaxParallelism(8) // one order per line: about 1 MiB of them at a time
            .pipe(FlowJson.parseAll(Order.class))
            .pipe(CommonsSamples::totals)
            .accumulate(CommonsSamples::merge)
            .collect()
        ;
    }
}
