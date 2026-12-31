package com.noleme.flow.playground.api;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.activation.Activation.State;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the dashboards of services/grafana ask for is what the playground gives. */
@QuarkusTest
class DashboardsTest extends RunningPlayground
{
    @TestHTTPResource(value = "/metrics", management = true) URI metrics;

    private static final Path DASHBOARDS = Path.of("../services/grafana/dashboards");
    private static final Pattern SERIES = Pattern.compile("([a-z][a-z0-9_]*)\\{([^\"}]*(?:\"[^\"]*\"[^\"}]*)*)}");
    private static final Pattern LABEL = Pattern.compile("(\\w+)(?:=~|!~|!=|=)\"[^\"]*\"");
    /* Prometheus itself makes them */
    private static final Set<String> OF_PROMETHEUS = Set.of("up", "job");

    /* Joins two streams by time, one of whose orders has no payment: it has all the metrics that a flow can have */
    private static final String STREAMS = """
        steps:
          orders-all:   { type: flow.input-json, config: { key: orders, default: [{ id: a, at: "2026-12-26T08:00:00Z" }, { id: b, at: "2026-12-26T09:00:00Z" }] } }
          orders-one:   { type: flow.each, in: orders-all }
          orders:       { type: flow.timed, in: orders-one, config: { field: at } }
          payments-all: { type: flow.input-json, config: { key: payments, default: [{ order: a, at: "2026-12-26T08:01:00Z" }] } }
          payments-one: { type: flow.each, in: payments-all }
          payments:     { type: flow.timed, in: payments-one, config: { field: at } }
          paid:         { type: flow.join-streams, in: [orders, payments], config: { on: id, otherOn: order, within: PT5M } }
          seen:         { type: flow.sample, in: paid, config: { name: seen, last: 1 } }
        """;

    @Test
    void everyMetricThatTheyShowExists() throws IOException
    {
        this.awaitState(this.run(this.flow(STREAMS), STREAMS, Map.of()), State.SUCCEEDED);
        /* The pauses are only there after the first one, and a moment after it */
        System.gc();
        this.await(() -> this.labels().containsKey("jvm_gc_pause_seconds_sum"));

        var given = this.labels();
        var missing = new TreeSet<String>();
        try (var files = Files.list(DASHBOARDS)) {
            for (var file : files.toList())
            {
                var asked = Formats.JSON.readTree(file.toFile()).findValuesAsString("expr");
                assertTrue(asked.size() > 10, file + " asks for " + asked.size());
                for (var query : asked)
                    for (var series = SERIES.matcher(query); series.find(); )
                    {
                        var name = series.group(1);
                        if (OF_PROMETHEUS.contains(name))
                            continue;
                        if (!given.containsKey(name))
                            missing.add(name);
                        else
                            LABEL.matcher(series.group(2)).results().map(label -> label.group(1)).filter(label -> !OF_PROMETHEUS.contains(label) && !given.get(name).contains(label)).forEach(label -> missing.add(name + " by " + label));
                    }
            }
        }
        assertEquals(Set.of(), missing);
    }

    /** Of each metric. */
    private Map<String, Collection<String>> labels()
    {
        Map<String, Collection<String>> all = new HashMap<>();
        given().get(this.metrics).asString().lines().filter(line -> !line.startsWith("#")).forEach(line -> {
            var name = line.split("[{ ]", 2)[0];
            var labels = all.computeIfAbsent(name, _ -> new TreeSet<>());
            LABEL.matcher(line).results().forEach(label -> labels.add(label.group(1)));
        });
        return all;
    }
}
