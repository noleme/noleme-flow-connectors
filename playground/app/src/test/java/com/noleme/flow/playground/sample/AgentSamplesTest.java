package com.noleme.flow.playground.sample;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.activation.ActivationStore;
import com.noleme.flow.playground.engine.workspace.Badge;
import com.noleme.flow.playground.engine.workspace.ProvisionedWorkspaces;
import com.noleme.flow.playground.engine.workspace.Workspaces;
import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Function;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The model is made up: this tells whether the flows give their agents the right values, and not whether a model answers well.
 */
@QuarkusTest
class AgentSamplesTest
{
    @Inject ProvisionedWorkspaces provisioned;
    @Inject Workspaces workspaces;
    @Inject ActivationStore activations;

    private HttpServer api;
    private String workspace;
    /** From what an agent is asked to its answer. */
    private volatile Function<String, String> model = _ -> "A text";
    private final Queue<String> asked = new ConcurrentLinkedQueue<>();

    private static final Duration PATIENCE = Duration.ofSeconds(20);
    private static final String REFUSAL = "I can't read this";

    @BeforeEach
    void start() throws IOException
    {
        this.api = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.api.createContext("/v1/chat/completions", exchange -> {
            var message = Formats.JSON.readTree(exchange.getRequestBody()).path("messages").valueStream().filter(one -> one.path("role").asString().equals("user")).findFirst().orElseThrow().path("content").asString();
            this.asked.add(message);
            var said = this.model.apply(message);
            var answer = Map.of("choices", List.of(Map.of("finish_reason", "stop", "message", Map.of("role", "assistant", said.equals(REFUSAL) ? "refusal" : "content", said))));
            var bytes = Formats.JSON.writeValueAsBytes(answer);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        this.api.start();

        var made = this.workspaces.create("workspace " + UUID.randomUUID(), "");
        this.workspace = this.workspaces.save(made.id(), made.version(), made.name(), "", Badge.NONE, "connections: { model: { type: agent, config: { model: { provider: COMPATIBLE, base: \"http://127.0.0.1:" + this.api.getAddress().getPort() + "/v1\", name: small } } } }").id();
    }

    @AfterEach
    void stop()
    {
        this.api.stop(0);
    }

    @Test
    void theyOnlyNeedAModel()
    {
        var files = this.provisioned.all().get("agents").flows();
        assertEquals(8, files.size());
        for (var file : files)
            request().body(Map.of("yaml", FlowFile.read(file).yaml())).post("/api/check?workspace={id}", this.workspace).then().statusCode(200).body("payload.problems", equalTo(List.of()));
    }

    @Test
    void anInvoiceThatDoesNotAddUpIsAskedAbout() throws Exception
    {
        this.model = message -> {
            if (message.contains("don't add up"))
                return "The supplier is wrong";
            if (message.contains("F-2041"))
                return invoice("F-2041", "320.0", "64.0", "384.0");
            /* One cent of the parts is lost in a double, and one amount isn't there */
            if (message.contains("R-12"))
                return invoice("R-12", "599.5", "119.9", "719.4");
            if (message.contains("88-117"))
                return invoice("88-117", "null", "47.0", "282.0");
            if (message.contains("7730"))
                return invoice("7730", "145.5", "29.1", "184.6");
            return "{\"invoice\":null,\"supplier\":\"Quick Post\",\"before_tax\":null,\"tax\":null,\"total\":null,\"due\":null}";
        };
        var results = this.run("invoices-to-check");

        assertEquals(List.of("F-2041", "R-12"), results.at("/to-pay/value").valueStream().map(one -> one.path("invoice").asString()).sorted().toList());
        assertEquals(List.of("7730", "88-117"), results.at("/to-check/value").valueStream().map(one -> one.at("/invoice/invoice").asString()).sorted().toList());
        assertEquals("The supplier is wrong", results.at("/to-check/value/0/why").asString());
        assertEquals(5 + 2, this.asked.size());
    }

    /* One that it can't read may be an invoice, and one that it can't explain is still wrong */
    @Test
    void noInvoiceIsLostWhenTheModelDoesNotAnswer() throws Exception
    {
        this.model = message -> message.contains("88-117") && !message.contains("don't add up") ? invoice("88-117", "235.0", "47.0", "283.0") : REFUSAL;
        var results = this.run("invoices-to-check");

        assertEquals(List.of("88-117"), results.at("/to-check/value").valueStream().map(one -> one.at("/invoice/invoice").asString()).toList());
        assertEquals("The model gave no answer", results.at("/to-check/value/0/why").asString());
        assertEquals(List.of(1, 3, 4, 5), results.at("/to-read/value").valueStream().map(one -> one.at("/value/mail").asInt()).sorted().toList());
        assertTrue(results.at("/to-read/value/0/error").asString().contains(REFUSAL), results.toString());
    }

    @Test
    void aLetterThatTheModelCannotReadIsForSomeoneToRead() throws Exception
    {
        this.model = message -> {
            if (message.startsWith("Draft"))
                return "We are sorry";
            return message.contains("Bob") ? REFUSAL : "{\"customer\":\"A customer\",\"order\":null,\"wants\":\"answer\",\"unhappy\":" + message.contains("Eve") + "}";
        };
        var results = this.run("letters-to-answer");

        assertEquals(List.of(1, 3, 4, 5), results.at("/requests/value").valueStream().map(one -> one.path("id").asInt()).sorted().toList());
        assertEquals("[\"We are sorry\"]", results.at("/drafts/value").toString());
        assertEquals("[2]", results.at("/to-read/value").valueStream().map(one -> one.at("/value/id").asInt()).toList().toString());
    }

    @Test
    void aTextThatSaysTooMuchIsWrittenAgain() throws Exception
    {
        this.model = message -> {
            if (message.startsWith("Compare"))
                return message.contains("teapot") ? "{\"wrong\":[\"keeps tea hot\"],\"publish\":false}" : "{\"wrong\":[],\"publish\":true}";
            return message.startsWith("Write this text again") && message.contains("keeps tea hot") ? "Second text" : "First text";
        };
        var texts = this.run("product-texts").at("/texts/value");

        assertEquals(List.of("Blue mug: First text", "Green teapot: Second text", "Tea towel: First text"), texts.valueStream().map(one -> one.path("name").asString() + ": " + one.path("text").asString()).sorted().toList());
        assertTrue(texts.valueStream().allMatch(one -> one.path("first_draft").asString().equals("First text")), texts.toString());
        assertEquals(3 + 3 + 1, this.asked.size());
    }

    @Test
    void theLastReaderHasTheRemarksOfTheOthers() throws Exception
    {
        this.model = message -> {
            if (message.startsWith("Three people"))
                return List.of("too long", "43,200 euros", "no date").stream().allMatch(message::contains) ? "Don't sign" : "Something is missing";
            return message.startsWith("What does this contract cost") ? "43,200 euros" : message.startsWith("What can go wrong") ? "too long" : "no date";
        };
        var results = this.run("contract-read-by-three");

        assertEquals("Don't sign", results.at("/advice/value").asString());
        assertEquals("43,200 euros", results.at("/law-and-money/value/money").asString());
        assertEquals(4, this.asked.size());
    }

    private static String invoice(String number, String before, String tax, String total)
    {
        return "{\"invoice\":\"" + number + "\",\"supplier\":\"A supplier\",\"before_tax\":" + before + ",\"tax\":" + tax + ",\"total\":" + total + ",\"due\":\"2027-01-31\"}";
    }

    /** @return the results of the run */
    private JsonNode run(String name) throws Exception
    {
        var yaml = FlowFile.read("flows/agents/" + name + ".yml").yaml();
        String flow = request().body(Map.of("title", name + " " + UUID.randomUUID(), "yaml", yaml)).post("/api/flows?workspace={id}", this.workspace).then().statusCode(200).extract().path("payload.id");
        String run = request().body(Map.of("inputs", Map.of())).post("/api/flows/{id}/activations", flow).then().statusCode(200).extract().path("payload.id");

        long end = System.nanoTime() + PATIENCE.toNanos();
        while (!this.activations.find(run).orElseThrow().state().isOver())
        {
            assertTrue(System.nanoTime() < end, "It doesn't come");
            Thread.sleep(20);
        }
        var outcome = this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow();
        assertEquals(State.SUCCEEDED, this.activations.find(run).orElseThrow().state(), outcome.toString());
        return outcome.path("results");
    }

    private static RequestSpecification request()
    {
        return given().contentType(ContentType.JSON).header("X-Requested-With", "JavaScript");
    }
}
