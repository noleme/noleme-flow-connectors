package com.noleme.flow.connect.agent.tool;

import com.noleme.flow.connect.support.FakeWeb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerToolsTest
{
    private FakeWeb web;

    private static final JsonMapper JSON = new JsonMapper();

    @BeforeEach
    void start() throws Exception
    {
        this.web = new FakeWeb();
        FakeTickets.at(this.web, "/mcp?shop=1");
    }

    @AfterEach
    void stop()
    {
        this.web.close();
    }

    @Test
    void givesTheToolsOfAServer() throws Exception
    {
        try (var server = new ServerTools(this.server(Optional.empty()))) {
            var tools = server.all();
            assertEquals(List.of("tickets_close_all", "tickets_search"), tools.stream().map(AgentTool::name).toList());
            var search = tools.getLast();
            assertEquals("Finds tickets", search.description());
            assertEquals("{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}", JSON.writeValueAsString(search.schema()));
            assertEquals("2 tickets\nabout mugs", search.run("{\"text\":\"mugs\"}"));
            assertEquals("not allowed", assertThrows(IOException.class, () -> tools.getFirst().run("")).getMessage());
        }
        assertTrue(this.web.requests().stream().filter(request -> request.method().equals("POST")).allMatch(request -> request.headers().get("Authorization").equals(List.of("Bearer t0ken"))));
    }

    @Test
    void givesOnlyTheChosenOnes() throws Exception
    {
        try (var server = new ServerTools(this.server(Optional.of(List.of("search"))))) {
            assertEquals(List.of("tickets_search"), server.all().stream().map(AgentTool::name).toList());
        }
        try (var server = new ServerTools(this.server(Optional.of(List.of("find"))))) {
            assertEquals("The MCP server tickets has no tool named find", assertThrows(IOException.class, server::all).getMessage());
        }
    }

    @Test
    void tellsThatAServerIsNotThere()
    {
        this.web.close();
        try (var server = new ServerTools(this.server(Optional.empty()))) {
            assertTrue(assertThrows(IOException.class, server::all).getMessage().startsWith("The MCP server tickets doesn't give its tools: "));
        }
    }

    @Test
    void refusesWhatCannotWork()
    {
        assertThrows(IllegalArgumentException.class, () -> new AgentServer("a:b", URI.create("https://example.org"), Map.of(), Optional.empty(), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new AgentServer("a", URI.create("example.org"), Map.of(), Optional.empty(), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new AgentTool("a b", "", Map.of(), _ -> ""));
        assertFalse(this.server(Optional.empty()).toString().contains("t0ken"));
    }

    private AgentServer server(Optional<List<String>> tools)
    {
        return new AgentServer("tickets", this.web.uri("/mcp?shop=1"), Map.of("Authorization", "Bearer t0ken"), tools, Duration.ofSeconds(5));
    }
}
