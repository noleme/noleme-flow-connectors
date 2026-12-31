package com.noleme.flow.playground.api.mcp;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class PlaygroundToolsTest
{
    private McpStreamableTestClient client;

    private static final String HELLO = """
        steps:
          who: { type: flow.input-string, config: { key: who, default: world } }
          result: { type: flow.collect, in: who, config: { name: greeting } }
        """;

    @BeforeEach
    void connect()
    {
        this.client = McpAssured.newConnectedStreamableClient();
    }

    @AfterEach
    void disconnect()
    {
        this.client.disconnect();
    }

    @Test
    void anAgentFindsItsWay()
    {
        assertTrue(this.items("modules", Map.of()).stream().anyMatch(module -> module.getString("name").equals("flow") && module.getJsonArray("steps").contains("flow.collect")));
        var s3 = new JsonObject(this.call("module", Map.of("name", "s3")));
        assertEquals("s3", s3.getJsonObject("connection").getString("type"));
        assertTrue(s3.getJsonArray("types").getJsonObject(0).getJsonObject("settings").containsKey("properties"));
        assertEquals(9, this.items("blueprints", Map.of()).size());
        assertEquals("now.date", this.items("variables", Map.of()).getFirst().getString("name"));
        assertEquals("default", this.items("workspaces", Map.of()).getFirst().getString("id"));
        this.client.when().toolsList(page -> assertTrue(page.tools().stream().noneMatch(tool -> tool.name().startsWith("delete")))).thenAssertResults();
    }

    @Test
    void anAgentWritesAFlowAndRunsIt() throws Exception
    {
        var checked = new JsonObject(this.call("checkFlow", Map.of("yaml", HELLO.replace("in: who", "in: nobody"))));
        assertEquals("result", checked.getJsonArray("problems").getJsonObject(0).getString("step"));

        var flow = new JsonObject(this.call("createFlow", Map.of("name", "by an agent", "yaml", HELLO)));
        var id = flow.getString("id");
        try {
            var saved = new JsonObject(this.call("saveFlow", Map.of("id", id, "version", 1, "yaml", "# Said hello\n" + HELLO)));
            assertEquals(2, saved.getInteger("version"));
            assertEquals(HELLO, this.call("versionText", Map.of("id", id, "version", 1)));
            assertEquals("{\"step\":\"result\",\"seen\":1,\"value\":\"world\"}", this.greeting(Map.of("id", id)));
            assertEquals("{\"step\":\"result\",\"seen\":1,\"value\":\"ada\"}", this.greeting(Map.of("id", id, "inputs", Map.of("who", "ada"))));
            assertEquals(2, new JsonObject(this.call("activations", Map.of("flow", id, "size", 1))).getInteger("total"));

            /* A list is given by its default too */
            var list = HELLO.replace("input-string", "input-list").replace("default: world", "default: [35, 2A]");
            assertEquals("{\"step\":\"result\",\"seen\":2,\"value\":[\"35\",\"2A\"]}", this.greeting(Map.of("id", id, "yaml", list)));
            assertEquals("{\"step\":\"result\",\"seen\":1,\"value\":[\"75\"]}", this.greeting(Map.of("id", id, "yaml", list, "inputs", Map.of("who", "75"))));

            assertTrue(this.refusal("saveFlow", Map.of("id", id, "version", 1, "yaml", HELLO)).endsWith("This flow was saved by someone else since version 1"));
            assertTrue(this.refusal("run", Map.of("id", id, "yaml", "steps: {}")).endsWith("This flow can't run: The flow has no step yet"));
            assertTrue(this.refusal("flow", Map.of("id", "nope")).endsWith("It doesn't exist, or no longer does"));
        }
        finally {
            given().header("X-Requested-With", "JavaScript").delete("/api/flows/" + id).then().statusCode(204);
        }
    }

    @Test
    void anAgentMakesAFlowAnApi()
    {
        var id = new JsonObject(this.call("createFlow", Map.of("name", "called by an agent", "yaml", HELLO))).getString("id");
        try {
            assertEquals("null", this.call("api", Map.of("id", id)));
            assertTrue(this.refusal("setApi", Map.of("id", id, "result", "hello")).endsWith("it has no result named hello. It has greeting"));
            var set = new JsonObject(this.call("setApi", Map.of("id", id, "verb", "PUT", "result", "greeting", "format", "TEXT", "asked", List.of("who"))));
            assertEquals("/api/flows/run/" + id, set.getString("path"));
            assertEquals("PUT", set.getJsonObject("endpoint").getString("verb"));
            assertEquals(set, new JsonObject(this.call("api", Map.of("id", id))));
            assertEquals(set, new JsonObject(this.call("removeApi", Map.of("id", id))));
            assertTrue(this.refusal("removeApi", Map.of("id", id)).endsWith("This flow has no API"));
        }
        finally {
            given().header("X-Requested-With", "JavaScript").delete("/api/flows/" + id).then().statusCode(204);
        }
    }

    /* In a workspace of its own: the default one has the flows that other tests schedule */
    @Test
    void anAgentSchedulesAFlow()
    {
        var workspace = this.workspace();
        var id = new JsonObject(this.call("createFlow", Map.of("name", "at its times", "yaml", HELLO.replace(", default: world", ""), "workspace", workspace))).getString("id");
        try {
            assertEquals("null", this.call("schedule", Map.of("id", id)));
            assertTrue(this.refusal("pauseSchedule", Map.of("id", id)).endsWith("This flow has no schedule: set one first"));

            var nightly = Map.of("kind", "cron", "expression", "0 2 * * *", "zone", "UTC");
            var inputs = Map.of("who", "${yesterday}");
            assertTrue(this.refusal("checkSchedule", Map.of("id", id, "when", nightly)).contains("who"));
            assertTrue(this.refusal("setSchedule", Map.of("id", id, "when", Map.of("kind", "cron", "expression", "nightly"), "inputs", inputs)).startsWith("\"nightly\" isn't a cron expression"));
            assertEquals("There is no time zone Mars", this.refusal("setSchedule", Map.of("id", id, "when", Map.of("kind", "cron", "expression", "0 2 * * *", "zone", "Mars"), "inputs", inputs)));
            assertTrue(this.refusal("setSchedule", Map.of("id", id, "when", Map.of("kind", "nightly"), "inputs", inputs)).startsWith("when can't be read: "));
            assertTrue(new JsonObject(this.call("checkSchedule", Map.of("id", id, "when", nightly, "inputs", inputs))).getJsonArray("next").getString(0).endsWith("T02:00:00Z"));
            assertEquals("null", this.call("schedule", Map.of("id", id)));

            var set = new JsonObject(this.call("setSchedule", Map.of("id", id, "when", nightly, "inputs", inputs)));
            assertEquals(3, set.getJsonArray("next").size());
            assertEquals(set, new JsonObject(this.call("schedule", Map.of("id", id))));
            var paused = new JsonObject(this.call("pauseSchedule", Map.of("id", id)));
            assertEquals(List.of(), paused.getJsonArray("next").getList());
            assertEquals(List.of(id), this.scheduled(workspace, "PAUSED"));
            assertEquals(List.of(), this.scheduled(workspace, "SCHEDULE"));
            var resumed = new JsonObject(this.call("resumeSchedule", Map.of("id", id)));
            assertEquals(set.getJsonArray("next"), resumed.getJsonArray("next"));
            for (var kept : List.of("when", "inputs"))
                assertEquals(set.getJsonObject("schedule").getValue(kept), resumed.getJsonObject("schedule").getValue(kept));

            assertEquals(resumed, new JsonObject(this.call("removeSchedule", Map.of("id", id))));
            assertEquals("null", this.call("schedule", Map.of("id", id)));
            /* On the clock of this machine */
            assertEquals(ZoneId.systemDefault().getId(), new JsonObject(this.call("checkSchedule", Map.of("id", id, "when", Map.of("kind", "cron", "expression", "0 2 * * *"), "inputs", inputs)))
                .getJsonObject("schedule").getJsonObject("when").getString("zone"));
        }
        finally {
            given().header("X-Requested-With", "JavaScript").delete("/api/flows/" + id).then().statusCode(204);
            given().header("X-Requested-With", "JavaScript").delete("/api/workspaces/" + workspace).then().statusCode(204);
        }
    }

    private String workspace()
    {
        return given().contentType(ContentType.JSON).header("X-Requested-With", "JavaScript").body(Map.of("name", "of an agent", "description", "Kept"))
            .post("/api/workspaces").then().statusCode(200).extract().<String>path("payload.id");
    }

    private List<String> scheduled(String workspace, String how)
    {
        return new JsonObject(this.call("flows", Map.of("workspace", workspace, "trigger", how))).getJsonArray("items").stream().map(flow -> ((JsonObject) flow).getString("id")).toList();
    }

    /* In a workspace of its own: what the default one shares is for the other tests too */
    @Test
    void anAgentSetsConnectionsUp()
    {
        var workspace = this.workspace();
        try {
            assertEquals(List.of("PROVISIONED"), this.items("connections", Map.of("workspace", workspace)).stream().map(one -> one.getString("scope")).distinct().toList());

            var wrong = "connections: { lake: { type: s3, config: { bucket: x } } }";
            var lake = this.items("connections", Map.of("workspace", workspace, "yaml", wrong)).stream().filter(one -> one.getString("name").equals("lake")).findFirst().orElseThrow();
            assertEquals("bucket", lake.getJsonArray("problems").getJsonObject(0).getString("setting"));
            assertTrue(this.items("connections", Map.of("workspace", workspace)).stream().noneMatch(one -> one.getString("name").equals("lake")));

            var right = wrong.replace("bucket: x", "region: eu-west-3");
            lake = this.items("saveConnections", Map.of("workspace", workspace, "version", 1, "yaml", right)).stream().filter(one -> one.getString("name").equals("lake")).findFirst().orElseThrow();
            assertEquals("WORKSPACE", lake.getString("scope"));
            var saved = this.items("workspaces", Map.of()).stream().filter(one -> one.getString("id").equals(workspace)).findFirst().orElseThrow();
            assertEquals(List.of("of an agent", "Kept", right, 2), List.of(saved.getString("name"), saved.getString("description"), saved.getString("yaml"), saved.getInteger("version")));
            assertTrue(this.refusal("saveConnections", Map.of("workspace", workspace, "version", 1, "yaml", "")).contains("saved by someone else"));
        }
        finally {
            given().header("X-Requested-With", "JavaScript").delete("/api/workspaces/" + workspace).then().statusCode(204);
        }
    }

    @Test
    void anAgentIsSparedTheRowsOfAChart() throws Exception
    {
        var yaml = """
            steps:
              many:     { type: flow.input-number, config: { key: many, default: 5 } }
              orders:   { type: shop.make-orders, in: many, config: { seed: 7 } }
              table:    { type: dflib.table-all, in: orders }
              dots:     { type: chart.scatter, in: table, config: { x: amount, y: amount } }
              greeting: { type: flow.collect, in: dots, config: { name: greeting } }
            """;
        var flow = new JsonObject(this.call("createFlow", Map.of("name", "with a chart", "yaml", yaml))).getString("id");
        try {
            var chart = new JsonObject(this.greeting(Map.of("id", flow))).getJsonObject("value");
            assertEquals("points", chart.getString("type"));
            assertEquals("{\"total\":5}", chart.getJsonObject("rows").encode());
        }
        finally {
            given().header("X-Requested-With", "JavaScript").delete("/api/flows/" + flow).then().statusCode(204);
        }
    }

    /* A page of another site could otherwise run flows here, from the browser of whoever opens it */
    @Test
    void anotherSiteIsRefused()
    {
        var list = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";
        for (var type : List.of("application/json", "text/plain"))
        {
            for (var origin : List.of("https://evil.example", "null", "not an address"))
                given().header("Content-Type", type).header("Origin", origin).body(list).post("/mcp").then().statusCode(403);
            given().header("Content-Type", type).header("Host", "evil.example").body(list).post("/mcp").then().statusCode(400);
        }
        given().header("Origin", "https://evil.example").get("/mcp/sse").then().statusCode(403);
    }

    private String greeting(Map<String, Object> asked) throws Exception
    {
        var id = new JsonObject(this.call("run", asked)).getString("id");
        for (int i = 0; i < 500; i++)
        {
            var one = new JsonObject(this.call("activation", Map.of("id", id)));
            /* While it runs, its outcome is what it has up to now */
            if (one.getJsonObject("activation").getString("endedAt") != null)
                return one.getJsonObject("outcome").getJsonObject("results").getJsonObject("greeting").encode();
            Thread.sleep(20);
        }
        throw new AssertionError("The run doesn't end");
    }

    private String call(String tool, Map<String, Object> given)
    {
        return this.answer(tool, given, false).getFirst();
    }

    /** The name of the exception goes before its message. */
    private String refusal(String tool, Map<String, Object> given)
    {
        return this.answer(tool, given, true).getFirst();
    }

    /** A list comes as a content for each of its items. */
    private List<JsonObject> items(String tool, Map<String, Object> given)
    {
        return this.answer(tool, given, false).stream().map(JsonObject::new).toList();
    }

    private List<String> answer(String tool, Map<String, Object> given, boolean isRefused)
    {
        var texts = new ArrayList<String>();
        this.client.when().toolsCall(tool, given, answer -> {
            answer.content().forEach(content -> texts.add(content.asText().text()));
            assertEquals(isRefused, answer.isError(), texts.toString());
        }).thenAssertResults();
        return texts;
    }
}
