package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.activation.Activation.Origin;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore.Filter;
import com.noleme.flow.playground.engine.flow.SavedFlow;
import com.noleme.flow.playground.engine.workspace.Workspace;
import com.noleme.flow.playground.sample.SampleWorld;
import io.restassured.http.ContentType;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Flows that programs call. A call can take three seconds here, and two can run at once. */
abstract class CallTests extends RunningPlayground
{
    private final SampleWorld world = bean(SampleWorld.class);

    private static final String PATH = "/api/flows/run/{id}";

    @Test
    void aFlowAnswersACall()
    {
        var flow = this.flow(ORDER);
        request().get("/api/flows/{id}/endpoint", flow.id()).then().statusCode(200).body("payload", equalTo(null));
        this.call(flow, "{}").statusCode(404).body("status.message", equalTo("This flow has no enabled API"));
        var asked = List.of("who", "many", "order", "tags");
        this.endpoint(flow, "all", "JSON", asked, Map.of("shop", "here")).statusCode(200).body("payload.path", equalTo("/api/flows/run/" + flow.id())).body("payload.problems", equalTo(List.of()));
        request().get("/api/flows/{id}/endpoint", flow.id()).then().body("payload.endpoint.asked", containsInAnyOrder(asked.toArray())).body("payload.endpoint.inputs", equalTo(Map.of("shop", "here"))).body("payload.problems", equalTo(List.of()));
        assertThat(request().queryParam("name", flow.name().orElseThrow()).get("/api/flows").then().extract().path("payload.items.endpoint.result"), equalTo(List.of("all")));

        var answer = this.call(flow, "{\"who\": \"Zoé\", \"many\": 2.50, \"order\": {\"id\": 1, \"lines\": [{\"sku\": \"a\"}]}, \"tags\": [\"x\", 1]}").statusCode(200).header("Content-Type", equalTo("application/json")).extract();
        assertEquals("{\"who\":\"Zoé\",\"many\":2.50,\"order\":{\"id\":1,\"lines\":[{\"sku\":\"a\"}]},\"tags\":[\"x\",\"1\"]}", answer.asString());
        var run = this.activations.find(answer.header("X-Run-Id")).orElseThrow();
        assertEquals(Origin.CALL, run.origin());
        assertEquals(State.SUCCEEDED, run.state());
        assertEquals(Map.of("who", "Zoé", "many", "2.50", "order", "{\"id\":1,\"lines\":[{\"sku\":\"a\"}]}", "tags", "[\"x\",1]", "shop", "here"), run.inputs());
        assertEquals("{\"who\":\"12\",\"many\":1,\"order\":{},\"tags\":[]}", this.call(flow, "{\"who\": 12, \"many\": null}").statusCode(200).extract().asString());

        this.endpoint(flow, "said", "TEXT", List.of("who"), Map.of("shop", "here", "who", "you")).statusCode(200);
        assertEquals("Hello you, é, from here", this.call(flow, "").statusCode(200).header("Content-Type", equalTo("text/plain;charset=UTF-8")).extract().asString());
        this.endpoint(flow, "said", "JSON", List.of("who"), Map.of("shop", "here")).statusCode(200);
        assertEquals("\"Hello you, é, from here\"", this.call(flow, "{\"who\": \"you\"}").statusCode(200).extract().asString());

        for (var wrong : Map.of(
            "{}", "who: a run needs a value for who",
            "{\"who\": \"a\", \"shop\": \"b\", \"x\": 1}", "a call has no input shop. It takes who, a call has no input x. It takes who",
            "[1]", "The inputs of a call are an object in JSON, such as {\"day\": \"2026-12-25\"}",
            "{\"who\": ", "The inputs of a call are an object in JSON, such as {\"day\": \"2026-12-25\"}"
        ).entrySet())
            this.call(flow, wrong.getKey()).statusCode(400).body("status.message", equalTo(wrong.getValue()));

        request().body(Map.of("result", "said", "isOn", false)).put("/api/flows/{id}/endpoint", flow.id()).then().statusCode(200);
        this.call(flow, "{}").statusCode(404);
        request().delete("/api/flows/{id}/endpoint", flow.id()).then().statusCode(204);
        request().get("/api/flows/{id}/endpoint", flow.id()).then().statusCode(200).body("payload", equalTo(null));
    }

    /* A page of another site can send a form or a text to this machine, and no JSON */
    @Test
    void anotherSiteCantCallAFlow()
    {
        var flow = this.flow(ORDER);
        this.endpoint(flow, "said", "TEXT", List.of(), Map.of("shop", "a", "who", "b")).statusCode(200);
        for (var type : List.of("text/plain", "application/x-www-form-urlencoded", "text/plain; a=application/json"))
            for (var site : List.of("https://example.com", "null"))
                given().header("Content-Type", type).header("Origin", site).body("{}").post("/api/flows/run/{id}", flow.id()).then().statusCode(403);
        given().contentType(ContentType.JSON).body("{}").post("/api/flows/{id}/stop", flow.id()).then().statusCode(403);
    }

    @Test
    void aFlowIsCalledWithTheVerbOfItsApi()
    {
        var flow = this.flow(ORDER);
        for (var verb : List.of("POST", "PUT", "PATCH"))
        {
            this.called(flow, verb, "said").statusCode(200).body("payload.endpoint.verb", equalTo(verb));
            assertEquals("\"Hello a, é, from here\"", given().contentType(ContentType.JSON).body("{\"who\": \"a\"}").request(verb, PATH, flow.id()).then().statusCode(200).header("Cache-Control", equalTo("no-store")).extract().asString());
        }
        given().get(PATH, flow.id()).then().statusCode(405).header("Allow", equalTo("PATCH")).body("status.message", equalTo("This flow is called with PATCH"));

        for (var verb : List.of("GET", "DELETE"))
        {
            this.called(flow, verb, "all").statusCode(200);
            assertEquals("{\"who\":\"Zoé & co\",\"many\":2.50,\"order\":{\"id\":1},\"tags\":[\"x\",\"y z\"]}",
                given().queryParam("who", "Zoé & co").queryParam("many", "2.50").queryParam("order", "{\"id\":1}").queryParam("tags", "x", "y z").request(verb, PATH, flow.id()).then().statusCode(200).extract().asString());
            assertEquals("{\"who\":\"a\",\"many\":1,\"order\":{},\"tags\":[\"x\"]}", given().queryParam("who", "a").queryParam("many", "").queryParam("tags", "x").request(verb, PATH, flow.id()).then().statusCode(200).extract().asString());
            given().request(verb, PATH, flow.id()).then().statusCode(400).body("status.message", equalTo("who: a run needs a value for who"));
            given().queryParam("who", "a").queryParam("shop", "b").request(verb, PATH, flow.id()).then().statusCode(400).body("status.message", startsWith("a call has no input shop"));
        }
        this.call(flow, "{\"who\": \"a\"}").statusCode(405);
    }

    /* A link or an image is enough to send a GET, and says nothing of JSON */
    @Test
    void anotherSiteCantCallAFlowWithAGet()
    {
        var flow = this.flow(ORDER);
        this.called(flow, "GET", "said").statusCode(200);
        for (var site : List.of("cross-site", "same-site"))
            given().header("Sec-Fetch-Site", site).queryParam("who", "a").get(PATH, flow.id()).then().statusCode(403);
        assertEquals(0, this.runs(flow, State.SUCCEEDED).size());
        for (var own : List.of("same-origin", "none"))
            given().header("Sec-Fetch-Site", own).queryParam("who", "a").get(PATH, flow.id()).then().statusCode(200);
        given().header("Sec-Fetch-Site", "cross-site").get("/api/flows").then().statusCode(200);
    }

    /* As curl and HTTPie do, which don't say that it's JSON unless they are told to */
    @Test
    void aProgramCallsAFlowWithoutHeaders() throws Exception
    {
        var flow = this.flow(ORDER);
        this.endpoint(flow, "said", "TEXT", List.of("who"), Map.of("shop", "a", "who", "b")).statusCode(200);
        try (var client = HttpClient.newHttpClient()) {
            var call = HttpRequest.newBuilder(address().resolve("/api/flows/run/" + flow.id()));
            assertEquals("Hello b, é, from a", client.send(call.copy().POST(BodyPublishers.noBody()).build(), BodyHandlers.ofString()).body());
            for (var type : List.of("application/x-www-form-urlencoded", "text/plain"))
                assertEquals("Hello c, é, from a", client.send(call.copy().header("Content-Type", type).POST(BodyPublishers.ofString("{\"who\": \"c\"}")).build(), BodyHandlers.ofString()).body());
            assertEquals("Hello c, é, from a", client.send(call.copy().POST(BodyPublishers.ofString("{\"who\": \"c\"}")).build(), BodyHandlers.ofString()).body());
        }
    }

    @Test
    void aFlowThatIsCalledKeepsItsConnectionsUntilItChanges()
    {
        var topic = "calls-" + UUID.randomUUID();
        var used = this.flow("""
            steps:
              text: { type: flow.input-string, config: { key: text } }
              said: { type: flow.collect, in: text, config: { name: said } }
            """);
        var yaml = """
            steps:
              text:   { type: flow.input-string, config: { key: text } }
              used:   { type: "flows.%s", in: text }
              sent:   { type: kafka.send, in: used, config: { topic: %s } }
              opened: { type: commons.open-text, in: used }
              parsed: { type: commons.parse-json, in: opened }
              result: { type: flow.collect, in: parsed, config: { name: result } }
            """.formatted(used.name().orElseThrow(), topic);
        var flow = this.flow(yaml);
        this.endpoint(flow, "result", "JSON", List.of("text"), Map.of()).statusCode(200);
        for (int i = 0; i < 3; i++)
            this.call(flow, "{\"text\": \"" + i + "\"}").statusCode(200);
        assertEquals(List.of(true), this.world.areOpen(topic));

        this.save(flow, 1, "# Changed\n" + yaml);
        this.call(flow, "{\"text\": \"4\"}").statusCode(200);
        this.await(() -> this.world.areOpen(topic).equals(List.of(false, true)));
        /* One that it uses counts too */
        this.save(used, 1, used.yaml() + "  more: { type: flow.text, config: { text: a } }\n");
        this.call(flow, "{\"text\": \"5\"}").statusCode(200);
        this.await(() -> this.world.areOpen(topic).equals(List.of(false, false, true)));
        /* A run can fail for a connection that broke */
        var run = this.call(flow, "{\"text\": \"not JSON\"}").statusCode(502).body("status.message", equalTo("The flow failed: its run shows why")).extract();
        assertEquals(State.FAILED, this.state(run.header("X-Run-Id")));
        assertEquals(run.header("X-Run-Id"), run.path("status.metadata.run"));
        this.await(() -> this.world.areOpen(topic).equals(List.of(false, false, false)));
        this.call(flow, "{\"text\": \"6\"}").statusCode(200);
        request().delete("/api/flows/{id}/endpoint", flow.id()).then().statusCode(204);
        this.await(() -> !this.world.areOpen(topic).contains(true));
        this.endpoint(flow, "result", "JSON", List.of("text"), Map.of()).statusCode(200);
        this.call(flow, "{\"text\": \"7\"}").statusCode(200);
        assertTrue(this.world.areOpen(topic).contains(true));
        request().delete("/api/flows/{id}", flow.id()).then().statusCode(204);
        this.await(() -> !this.world.areOpen(topic).contains(true));
    }

    @Test
    void aCallThatTakesTooLongIsStopped() throws Exception
    {
        var flow = this.flow(SLOW + "  result: { type: flow.collect-all, in: slowly, config: { name: all } }\n");
        this.endpoint(flow, "all", "JSON", List.of("orders"), Map.of()).statusCode(200);
        try (var calls = Executors.newVirtualThreadPerTaskExecutor()) {
            var both = List.of(calls.submit(() -> this.call(flow, "{}").extract()), calls.submit(() -> this.call(flow, "{}").extract()));
            this.await(() -> this.runs(flow, State.RUNNING).size() == 2);
            this.call(flow, "{\"orders\": 1}").statusCode(503).body("status.message", startsWith("Too many calls run at once"));
            for (var one : both)
            {
                assertEquals(504, one.get().statusCode());
                assertEquals("The flow took too long, and was stopped", one.get().path("status.message"));
                assertEquals(State.FAILED, this.state(one.get().path("status.metadata.run")));
            }
        }
        assertEquals(200, this.call(flow, "{\"orders\": 1}").extract().statusCode(), "there is room again");
    }

    /* It is given one more second to stop. A step that doesn't stop still has a place of the server */
    @Test
    void aCallIsAnsweredWhateverItsFlowDoes() throws Exception
    {
        var flow = this.flow("""
            steps:
              seconds: { type: flow.input-number, config: { key: seconds } }
              push:    { type: com.acme.doors.push, config: { seconds: "${seconds}" } }
              said:    { type: flow.collect, in: push, config: { name: said } }
            """);
        this.endpoint(flow, "said", "TEXT", List.of("seconds"), Map.of()).statusCode(200);
        try (var calls = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<ExtractableResponse<Response>> call = () -> this.call(flow, "{\"seconds\": 10}").extract();
            for (var one : calls.invokeAll(List.of(call, call)))
            {
                assertEquals(504, one.get().statusCode());
                assertEquals(State.RUNNING, this.state(one.get().path("status.metadata.run")));
            }
        }
        this.call(flow, "{\"seconds\": 0}").statusCode(503);
        this.await(() -> this.runs(flow, State.RUNNING).isEmpty());
        this.await(() -> this.call(flow, "{\"seconds\": 0}").extract().statusCode() == 200);
        assertEquals(2, this.runs(flow, State.FAILED).size());
    }

    /* The history of a flow that is called all the time still has the runs that someone started */
    @Test
    void callsLeaveTheOtherRunsOfAFlowAlone()
    {
        var flow = this.flow(ORDER);
        var first = this.run(flow, ORDER, Map.of("who", "a", "shop", "b"));
        this.awaitState(first, State.SUCCEEDED);
        this.endpoint(flow, "said", "TEXT", List.of("who"), Map.of("shop", "here")).statusCode(200);
        for (int i = 0; i < 5; i++)
            this.call(flow, "{\"who\": \"a\"}").statusCode(200);
        this.await(() -> this.activations.latest(Filter.of(flow.id()), FIRST).total() == 4);
        assertTrue(this.activations.find(first).isPresent());
    }

    @Test
    void aFlowThatCantAnswerIsNoApi()
    {
        var opened = this.flows.open(Workspace.DEFAULT, "never saved", ORDER);
        this.endpoint(opened, "all", "JSON", List.of(), Map.of()).statusCode(409).body("status.message", containsString("Save this flow first"));

        var flow = this.flow(ORDER);
        this.refusedEndpoint(flow, "nope", List.of("who", "shop"), Map.of(), "it has no result named nope. It has all, said");
        this.refusedEndpoint(flow, "all", List.of("who", "x"), Map.of("shop", "a"), "it has no input x");
        this.refusedEndpoint(flow, "all", List.of("who"), Map.of(), "shop: a run needs a value for shop");
        this.refusedEndpoint(flow, "all", List.of("who", "many", "shop"), Map.of("many", "0"), "many: many takes a number from 1, but got 0");
        this.refusedEndpoint(this.flow("steps: { a: { type: flow.text, config: { text: b } } }"), "a", List.of(), Map.of(), "it has no result to send back: add a flow.collect step");
        this.refusedEndpoint(this.flow("steps: { a: { type: flow.nope } }"), "a", List.of(), Map.of(), "a: there is no type flow.nope");
        this.refusedEndpoint(this.flow("""
            steps:
              read: { type: kafka.read, config: { topic: visits, group: calls } }
              all:  { type: flow.collect-all, in: read, config: { name: all } }
            """), "all", List.of(), Map.of(), "read: it runs until someone stops it, so a call would never be answered");
        /* It ends by itself, and starts again */
        this.schedule(flow, ALWAYS, Map.of("who", "a", "shop", "b"), true).statusCode(200);
        this.refusedEndpoint(flow, "all", List.of("who", "shop"), Map.of(), "it is always active: disable its schedule first");
        request().delete("/api/flows/{id}/schedule", flow.id()).then().statusCode(204);

        /* What was right can change */
        this.endpoint(flow, "all", "JSON", List.of("who"), Map.of("shop", "here")).statusCode(200);
        this.save(flow, 1, ORDER.replace("name: all", "name: other"));
        this.call(flow, "{\"who\": \"a\"}").statusCode(409).body("status.message", equalTo("This flow can't be called as it was last saved: its page shows why"));
        request().get("/api/flows/{id}/endpoint", flow.id()).then().body("payload.problems.message", equalTo(List.of("it has no result named all. It has other, said")));
        this.save(flow, 2, ORDER.replace("flow.merge", "flow.nope"));
        this.call(flow, "{\"who\": \"a\"}").statusCode(409);
        this.save(flow, 3, ORDER);
        this.call(flow, "{\"who\": \"a\"}").statusCode(200);
    }

    @Test
    void anAnswerIsSentAgainForAWhile() throws Exception
    {
        var flow = this.flow(ORDER);
        this.cached(flow, 2).statusCode(200).body("payload.endpoint.cacheSeconds", equalTo(2));
        request().get("/api/flows/{id}/endpoint", flow.id()).then().body("payload.endpoint.cacheSeconds", equalTo(2));

        var first = this.call(flow, "{\"who\": \"a\"}").statusCode(200).header("Age", equalTo(null)).extract();
        var again = this.call(flow, "{ \"who\": \"a\" }").statusCode(200).header("Content-Type", equalTo("text/plain;charset=UTF-8")).extract();
        assertTrue(Integer.parseInt(again.header("Age")) <= 2);
        assertEquals(List.of(first.asString(), first.header("X-Run-Id")), List.of(again.asString(), again.header("X-Run-Id")));
        assertEquals("Hello b, é, from here", this.call(flow, "{\"who\": \"b\"}").statusCode(200).header("Age", equalTo(null)).extract().asString());
        assertEquals(2, this.runs(flow, State.SUCCEEDED).size());
        this.await(() -> this.call(flow, "{\"who\": \"a\"}").extract().header("Age") == null);

        /* Neither those of another version, nor of another setting */
        this.cached(flow, 86_400).statusCode(200);
        this.call(flow, "{\"who\": \"a\"}").header("Age", equalTo(null));
        this.save(flow, 1, ORDER.replace("Hello", "Bye"));
        assertEquals("Bye a, é, from here", this.call(flow, "{\"who\": \"a\"}").header("Age", equalTo(null)).extract().asString());
        this.call(flow, "{\"who\": \"a\"}").header("Age", notNullValue());
        this.call(flow, "{\"nope\": 1}").statusCode(400);

        for (var wrong : List.of(0, -1, 86_401))
            this.cached(flow, wrong).statusCode(400).body("status.message", equalTo("an answer can be cached from 1 second to 1 day"));
    }

    @Test
    void theSameCallsAtOnceShareARunAndAFailureIsntKept() throws Exception
    {
        var flow = this.flow(SLOW + "  result: { type: flow.collect-all, in: slowly, config: { name: all } }\n");
        request().body(Map.of("result", "all", "asked", List.of("orders"), "cacheSeconds", 60, "isOn", true)).put("/api/flows/{id}/endpoint", flow.id()).then().statusCode(200);
        try (var calls = Executors.newVirtualThreadPerTaskExecutor()) {
            /* More than the two that can run at once */
            Callable<ExtractableResponse<Response>> call = () -> this.call(flow, "{\"orders\": 1}").extract();
            for (var one : calls.invokeAll(List.of(call, call, call, call)))
                assertEquals(200, one.get().statusCode());
            assertEquals(1, this.runs(flow, State.SUCCEEDED).size());
            Callable<ExtractableResponse<Response>> slow = () -> this.call(flow, "{}").extract();
            for (var one : calls.invokeAll(List.of(slow, slow, slow)))
                assertEquals(504, one.get().statusCode());
            assertEquals(1, this.runs(flow, State.FAILED).size());
            assertEquals(504, slow.call().statusCode());
            assertEquals(2, this.runs(flow, State.FAILED).size());
        }
    }

    private ValidatableResponse cached(SavedFlow flow, int seconds)
    {
        return request().body(Map.of("result", "said", "format", "TEXT", "asked", List.of("who"), "inputs", Map.of("shop", "here"), "cacheSeconds", seconds, "isOn", true)).put("/api/flows/{id}/endpoint", flow.id()).then();
    }

    private ValidatableResponse called(SavedFlow flow, String verb, String result)
    {
        return request().body(Map.of("verb", verb, "result", result, "asked", List.of("who", "many", "order", "tags"), "inputs", Map.of("shop", "here"), "isOn", true)).put("/api/flows/{id}/endpoint", flow.id()).then();
    }

    private void refusedEndpoint(SavedFlow flow, String result, List<String> asked, Map<String, String> inputs, String why)
    {
        this.endpoint(flow, result, "JSON", asked, inputs).statusCode(400).body("status.message", equalTo(why));
    }

    /** As a program does. */
    private ValidatableResponse call(SavedFlow flow, String inputs)
    {
        return given().contentType(ContentType.JSON).body(inputs).post("/api/flows/run/{id}", flow.id()).then();
    }
}
