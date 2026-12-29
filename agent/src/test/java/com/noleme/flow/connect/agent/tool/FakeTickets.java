package com.noleme.flow.connect.agent.tool;

import com.noleme.flow.connect.support.FakeWeb;
import com.sun.net.httpserver.HttpExchange;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * An MCP server with two tools, that says the least that it has to: {@code search} finds tickets, and {@code close.all} is never allowed.
 */
public final class FakeTickets
{
    private static final JsonMapper JSON = new JsonMapper();

    private FakeTickets() {}

    public static void at(FakeWeb web, String path)
    {
        web.put(path, exchange -> answer(web.requests().getLast(), exchange));
    }

    private static void answer(FakeWeb.Request asked, HttpExchange exchange) throws IOException
    {
        if (!asked.method().equals("POST"))
        {
            FakeWeb.page(405, "").handle(exchange);
            return;
        }
        var message = JSON.readTree(asked.body());
        if (message.path("id").isMissingNode())
        {
            FakeWeb.page(202, "").handle(exchange);
            return;
        }
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        FakeWeb.page(200, "{\"jsonrpc\":\"2.0\",\"id\":" + message.path("id") + ",\"result\":" + resultOf(message) + "}").handle(exchange);
    }

    private static String resultOf(JsonNode message)
    {
        return switch (message.path("method").asString()) {
            case "initialize" -> "{\"protocolVersion\":" + message.at("/params/protocolVersion") + ",\"capabilities\":{\"tools\":{}},\"serverInfo\":{\"name\":\"tickets\",\"version\":\"1\"}}";
            case "tools/list" -> """
                {"tools":[
                  {"name":"search","description":"Finds tickets","inputSchema":{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}},
                  {"name":"close.all","inputSchema":{"type":"object"}}
                ]}""";
            case "tools/call" -> message.at("/params/name").asString().equals("search")
                ? "{\"content\":[{\"type\":\"text\",\"text\":\"2 tickets\"},{\"type\":\"text\",\"text\":\"about " + message.at("/params/arguments/text").asString() + "\"}]}"
                : "{\"content\":[{\"type\":\"text\",\"text\":\"not allowed\"}],\"isError\":true}";
            default -> "{}";
        };
    }
}
