package com.noleme.flow.playground.api.access;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.api.access.FakeProvider.Someone;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** With a login and the demo. */
@QuarkusTest
@TestProfile(DemoTest.WithBoth.class)
class DemoTest
{
    @TestHTTPResource URI address;

    private static final Someone ANN = new Someone("1", "Ann", "ann@example.com", true, List.of("data-admins"));
    private static final Someone GUS = new Someone("8", "Gus", "gus@example.com", true, List.of("strangers"));
    private static final Someone EVE = new Someone("5", "Eve", "eve@example.com", true, List.of("strangers"));

    @Test
    void whoeverSignsInRunsTheDemo() throws Exception
    {
        try (var eve = Browser.of(this.address, EVE); var nobody = Browser.ofNobody(this.address)) {
            assertEquals(499, nobody.ask("GET", "/api/workspaces", "").statusCode());
            var seen = eve.get("GET", "/api/workspaces", "").valueStream().map(one -> one.path("id").asString()).collect(Collectors.toSet());
            assertEquals(Set.of("demo", "open-data", "agents"), seen);
            assertEquals("demo", eve.get("GET", "/api/me", "").path("home").asString());
            assertEquals(404, eve.ask("GET", "/api/flows?workspace=default", "").statusCode());

            var flow = eve.get("GET", "/api/flows/named/sales-report", "");
            var one = "/api/flows/" + flow.path("id").asString();
            assertEquals(200, eve.ask("POST", one + "/activations", json(Map.of("yaml", flow.path("yaml").asString(), "inputs", Map.of()))).statusCode());
            assertEquals(403, eve.ask("PUT", one, json(Map.of("version", 1, "yaml", "steps: {}"))).statusCode());
            assertEquals(403, eve.ask("DELETE", one, "").statusCode());
        }
    }

    /* They have no session, and don't say that they are the page */
    @Test
    void flowsReachTheShopWithoutSigningIn() throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            assertEquals(200, client.send(HttpRequest.newBuilder(this.address.resolve("/partner/products")).build(), BodyHandlers.discarding()).statusCode());
            var said = HttpRequest.newBuilder(this.address.resolve("/demo/chat/orders")).header("Content-Type", "application/json").POST(BodyPublishers.ofString("{\"text\": \"Hello\"}"));
            assertEquals(200, client.send(said.build(), BodyHandlers.discarding()).statusCode());
            assertTrue(client.send(HttpRequest.newBuilder(this.address.resolve("/demo/")).build(), BodyHandlers.ofString()).body().contains("<p>Hello</p>"));
        }
    }

    /* The account of the server pays for it */
    @Test
    void theAssistantTakesARoleThatWasGiven() throws Exception
    {
        try (var ann = Browser.of(this.address, ANN); var gus = Browser.of(this.address, GUS)) {
            var said = json(Map.of("text", "Hello", "workspace", "demo"));
            assertFalse(gus.get("GET", "/api/me", "").path("mayChat").asBoolean());
            assertEquals(403, gus.ask("POST", "/api/chats", "").statusCode());
            assertEquals(403, gus.ask("GET", "/api/chats/nope/messages", "").statusCode());
            assertEquals(403, gus.ask("POST", "/api/chats/nope/messages", said).statusCode());
            assertEquals(403, gus.ask("DELETE", "/api/chats/nope/answer", "").statusCode());
            assertEquals(403, gus.ask("PUT", "/api/chats/nope/asks/nope", json(Map.of("reply", "YES"))).statusCode());

            var id = ann.get("GET", "/api/users", "").valueStream().filter(one -> one.path("name").asString().equals("Gus")).findFirst().orElseThrow().path("id").asString();
            var role = "/api/users/" + id + "/role";
            assertEquals(204, ann.ask("PUT", role, json(Map.of("role", "VIEWER"))).statusCode());
            assertTrue(gus.get("GET", "/api/me", "").path("mayChat").asBoolean());
            var chat = "/api/chats/" + gus.get("POST", "/api/chats", "").path("id").asString();

            assertEquals(204, ann.ask("DELETE", role, "").statusCode());
            assertEquals(403, gus.ask("POST", chat + "/messages", said).statusCode(), "it was taken back");
        }
    }

    private static String json(Object value)
    {
        return Formats.JSON.writeValueAsString(value);
    }

    public static final class WithBoth implements QuarkusTestProfile
    {
        @Override
        public List<TestResourceEntry> testResources()
        {
            return List.of(new TestResourceEntry(FakeProvider.class));
        }
    }
}
