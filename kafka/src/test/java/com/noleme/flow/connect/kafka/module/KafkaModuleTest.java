package com.noleme.flow.connect.kafka.module;

import com.noleme.flow.DeadLetter;
import com.noleme.flow.connect.commons.module.CommonsModule;
import com.noleme.flow.connect.kafka.KafkaProperties;
import com.noleme.flow.connect.kafka.KafkaReader;
import com.noleme.flow.connect.kafka.KafkaSession;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.Checked;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.run.Pace;
import com.noleme.flow.connect.module.run.Watcher;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.support.Broker;
import com.noleme.flow.connect.support.Runner;
import com.noleme.flow.io.output.Output;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KafkaModuleTest
{
    private final Broker broker = new Broker().topic("orders", 1).topic("prices", 1);

    private static final SecretResolver NO_SECRETS = _ -> Optional.empty();
    private static final String EVENTS = "connections: { events: { type: kafka, config: { servers: none } } }\n";

    /* What is left is for the next run */
    @ParameterizedTest @EnumSource
    void aRunReadsNoMoreThanItsLimit(Runner runner) throws Exception
    {
        for (int i = 0; i < 5; i++)
            this.broker.send("orders", 0, "o" + i);
        var flow = this.flow("""
            steps:
              records: { type: kafka.available, config: { topic: orders, group: totals, limit: 2, timed: false } }
              all: { type: flow.all, in: records }
              result: { type: flow.collect, in: all, config: { name: read } }
            """);

        for (int committed : List.of(2, 4, 5, 5))
        {
            try (var connections = flow.connect(NO_SECRETS)) {
                runner.run(flow.build(connections.and()));
            }
            assertEquals(committed, this.broker.committed("orders", 0));
        }
    }

    @ParameterizedTest @EnumSource
    void aRunThatIsEndedBeforeItsLimit(Runner runner) throws Exception
    {
        this.broker.send("orders", 0, "o");
        var flow = this.flow("""
            steps:
              records: { type: kafka.read, config: { topic: orders, group: totals, limit: 2, timed: false } }
              all: { type: flow.all, in: records }
              result: { type: flow.collect, in: all, config: { name: read } }
            """);
        try (var connections = flow.connect(NO_SECRETS)) {
            var run = runner.start(flow.build(connections.and()));
            while (this.broker.delivered("orders") == 0)
                Thread.sleep(5);
            assertTrue(run.end(Duration.ofSeconds(20)));
            assertEquals(1, ((List<?>) run.output().get("read")).size());
        }
        assertEquals(1, this.broker.committed("orders", 0));
    }

    /* Nothing comes after them. The run is ended then, which gives what it kept */
    @ParameterizedTest @EnumSource
    void aPeriodClosesEvenIfTheTopicIsQuiet(Runner runner) throws Exception
    {
        this.broker.send("orders", 0, Instant.ofEpochSecond(100), "o1");
        this.broker.send("orders", 0, Instant.ofEpochMilli(100_500), "o2");
        var output = this.runUntilSeen(runner, 1, this.flow("""
            steps:
              records: { type: kafka.read, config: { topic: orders, group: totals, late: PT0S } }
              seconds: { type: flow.per-period, in: records, config: { every: PT1S } }
              seen: { type: flow.sample, in: seconds.items, config: { name: seen } }
              result: { type: flow.collect-all, in: seconds.start, config: { name: seconds } }
            """));
        assertEquals(List.of(Instant.ofEpochSecond(100)), output.get("seconds"));
        assertEquals(2, this.broker.committed("orders", 0));
    }

    /* The price is older than the orders, and stays the last one */
    @ParameterizedTest @EnumSource
    void aJoinDoesntWaitForAQuietTopic(Runner runner) throws Exception
    {
        this.broker.send("prices", 0, Instant.ofEpochSecond(100), "{\"sku\": \"a\", \"price\": 5}");
        this.broker.send("orders", 0, Instant.ofEpochMilli(100_500), "{\"sku\": \"a\"}");
        this.broker.send("orders", 0, Instant.ofEpochMilli(100_600), "{\"sku\": \"b\"}");
        var output = this.runUntilSeen(runner, 2, this.flow("""
            steps:
              o: { type: kafka.read, config: { topic: orders, group: priced, late: PT0S } }
              orders: { type: commons.from-json, in: o }
              p: { type: kafka.read, config: { topic: prices, group: priced, late: PT0S } }
              prices: { type: commons.from-json, in: p }
              priced: { type: flow.join-streams, in: [orders, prices], config: { on: sku, within: PT1S, which: LATEST } }
              seen: { type: flow.sample, in: priced, config: { name: seen } }
              result: { type: flow.collect-all, in: priced, config: { name: priced } }
            """));
        assertEquals("[{\"sku\":\"a\",\"price\":5}, {\"sku\":\"b\"}]", output.get("priced").toString());
    }

    @Test
    void aRunThatWaitsForWhatComesNeverEnds()
    {
        assertEquals(List.of("read"), this.flow("""
            steps:
              read: { type: kafka.read, config: { topic: orders, group: totals } }
              held: { type: kafka.available, config: { topic: orders, group: totals } }
            """).endless());
    }

    private Checked flow(String steps)
    {
        var module = new KafkaModule((_, _) -> new KafkaSession(_ -> () -> new KafkaReader(this.broker.consumer(), KafkaProperties.of(Duration.ZERO)), () -> { throw new AssertionError("nothing is sent"); }));
        var flow = new FlowTypes(List.of(module, new CommonsModule())).check(FlowDefinition.ofYaml(EVENTS + steps));
        assertEquals(List.of(), flow.problems());
        return flow;
    }

    /** Someone ends each of its streams once that many values were seen. */
    private Output runUntilSeen(Runner runner, int howMany, Checked flow) throws Exception
    {
        var seen = new AtomicInteger();
        var watcher = new Watcher()
        {
            @Override
            public void failed(String step, DeadLetter<?> letter)
            {
                throw new AssertionError(step + " failed", letter.cause());
            }

            @Override
            public void saw(String step, String name, int last, Object value)
            {
                seen.incrementAndGet();
            }

            @Override
            public Pace paceOf(String step)
            {
                return seen.get() < howMany ? Pace.GO_ON : Pace.STOP;
            }
        };
        try (var connections = flow.connect(NO_SECRETS)) {
            return runner.run(flow.build(connections.and(FlowTypes.FLOW.with(watcher))));
        }
    }
}
