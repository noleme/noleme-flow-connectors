package com.noleme.flow.connect.agent.module;

import com.noleme.flow.Flow;
import com.noleme.flow.connect.agent.Agent;
import com.noleme.flow.connect.agent.AgentApi;
import com.noleme.flow.connect.agent.AgentApi.Server;
import com.noleme.flow.connect.agent.AgentTask;
import com.noleme.flow.connect.agent.FlowAgent;
import com.noleme.flow.connect.agent.provider.Anthropic;
import com.noleme.flow.connect.agent.provider.ClaudeCode;
import com.noleme.flow.connect.agent.provider.Compatible;
import com.noleme.flow.connect.agent.provider.OpenAi;
import com.noleme.flow.connect.agent.provider.Provider;
import com.noleme.flow.connect.module.definition.FlowDefinition;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.settings.Secret;
import com.noleme.flow.connect.support.FakeWeb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The API is made up: nothing is sent to the real one. */
class AgentModuleTest
{
    private FakeWeb web;

    private static final FlowTypes TYPES = new FlowTypes(List.of(new AgentModule()));

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
    }

    @AfterEach
    void stop()
    {
        this.web.close();
    }

    @Test
    void aFlowAsksAndExtracts() throws Exception
    {
        this.web.put("/v1/chat/completions", "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"city\\\":\\\"Brest\\\",\\\"rain\\\":7.5}\"}}]}");
        var flow = TYPES.check(FlowDefinition.ofYaml("""
            connections:
              model:
                type: agent
                config:
                  model:
                    provider: COMPATIBLE
                    name: a-model
                    key: { secret: MODEL_KEY }
                    base: %s
            steps:
              report: { type: flow.list, config: { items: [{ city: Brest }] } }
              weather:
                type: agent.extract
                connection: model
                in: report
                config:
                  prompt: Read this report
                  effort: LOW
                  fields: [{ name: city }, { name: rain, type: NUMBER, description: In millimetres }]
              found: { type: flow.collect, in: weather, config: { name: weather } }
              said:  { type: agent.ask, connection: model, in: report, config: { prompt: Sum it up, instructions: Be brief } }
              told:  { type: flow.collect, in: said, config: { name: said } }
            """.formatted(this.web.uri("/v1")))).forRun(Map.of());
        assertEquals(List.of(), flow.problems());

        try (var connections = flow.connect(name -> Optional.of("value of " + name))) {
            var output = Flow.createPipeline(flow.build(connections.and())).run(flow.input());
            assertEquals("{city=Brest, rain=7.5}", output.get("weather").toString());
            assertEquals("{\"city\":\"Brest\",\"rain\":7.5}", output.get("said").toString());
        }
        for (var request : this.web.requests())
            assertEquals(List.of("Bearer value of MODEL_KEY"), request.headers().get("Authorization"));
        var extract = this.web.requests().stream().map(FakeWeb.Request::body).filter(body -> body.contains("Read this report")).findFirst().orElseThrow();
        assertTrue(extract.contains("[{\\\"city\\\":\\\"Brest\\\"}]") && extract.contains("\"reasoning_effort\":\"low\""), extract);
    }

    @Test
    void whatCannotWorkIsToldBeforeARun()
    {
        var problems = TYPES.check(FlowDefinition.ofYaml("""
            connections: { model: { type: agent, config: { model: { provider: COMPATIBLE, name: a-model, web: true } } } }
            steps:
              text: { type: flow.text, config: { text: a } }
              said: { type: agent.ask, connection: model, in: text, config: { effort: HUGE } }
            """)).problems().toString();
        assertTrue(problems.contains("prompt") && problems.contains("effort") && problems.contains("model.base") && problems.contains("model.web"), problems);
    }

    @Test
    void aConnectionOpensAnyProvider() throws Exception
    {
        var second = Duration.ofSeconds(1);
        var key = new Secret("KEY");
        for (var provider : List.of(
            new Anthropic("a-model", key, true, Optional.of(List.of("example.org")), Optional.empty(), second, 1),
            new OpenAi("a-model", key, Optional.of(URI.create("https://proxy.example.org/v1")), second, 1),
            new Compatible("a-model", URI.create("http://localhost:11434/v1"), Optional.empty(), second, 1),
            new ClaudeCode(Optional.empty(), true, second)
        ))
            try (var agent = open(provider)) {
                assertThrows(IllegalArgumentException.class, () -> FlowAgent.ask(agent, AgentTask.of("Sum it up").withServers("wiki")).transform("a value"));
            }

        assertThrows(IllegalArgumentException.class, () -> new Anthropic("a-model", key, false, Optional.of(List.of("example.org")), Optional.empty(), second, 1));
        assertThrows(IllegalArgumentException.class, () -> open(new Compatible("a-model", URI.create("localhost:11434"), Optional.empty(), second, 1)));
        assertThrows(IllegalArgumentException.class, () -> open(new OpenAi(" ", key, Optional.empty(), second, 1)));
    }

    private static Agent open(Provider provider)
    {
        var tickets = new Server("tickets", URI.create("https://tickets.example.org/mcp"), Optional.of(new Secret("TICKETS")), Optional.empty(), Duration.ofSeconds(1));
        return new AgentApi(provider, Optional.of(List.of(tickets))).open(name -> Optional.of("value of " + name));
    }
}
