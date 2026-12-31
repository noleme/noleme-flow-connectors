package com.noleme.flow.playground.api.access;

import com.noleme.flow.connect.module.definition.Formats;
import com.noleme.flow.playground.api.access.FakeProvider.Someone;
import com.noleme.flow.playground.engine.access.Preferences;
import com.noleme.flow.playground.engine.chat.Said;
import com.noleme.flow.playground.engine.chat.assistant.Assistant;
import com.noleme.flow.playground.sample.demo.PartnerResource;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkus.arc.Arc;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.vertx.core.MultiMap;
import jakarta.enterprise.inject.Any;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.Path;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** With a login: who gets in, and what each of them may do. */
@QuarkusTest
@TestProfile(LoginTest.WithLogin.class)
class LoginTest
{
    @TestHTTPResource URI address;
    @TestHTTPResource(value = "", management = true) URI management;
    @ConfigProperty(name = "playground.login.server") String provider;

    private static final Someone ANN = new Someone("1", "Ann", "ann@example.com", true, List.of("data-admins"));
    private static final Someone BOB = new Someone("2", "Bob", "bob@example.com", true, List.of("staff"));
    /** They only have what they are given in a workspace: one changes it, one looks at it, and one runs its flows. */
    private static final Someone CYD = new Someone("3", "Cyd", "cyd@example.com", true, List.of());
    private static final Someone DAN = new Someone("4", "Dan", "dan@example.com", true, List.of());
    private static final Someone FAY = new Someone("8", "Fay", "fay@example.com", true, List.of());
    private static final Someone GIL = new Someone("9", "Gil", "gil@example.com", true, List.of(FakeProvider.BRIEF));
    private static final Someone EVE = new Someone("5", "Eve", "eve@example.com", true, List.of("strangers"));

    /** A program: it calls flows, and sees nothing. */
    private static final Someone IRA = new Someone("10", "Ira", "ira@example.com", true, List.of());

    private static final String YAML = "steps: { a: { type: flow.text, config: { text: one } }, b: { type: flow.collect, in: a, config: { name: said } } }";
    private static final String TEXT = json(Map.of("yaml", YAML));

    private Browser ann;
    private String flow;
    private String run;

    @BeforeEach
    void makeATeam() throws Exception
    {
        this.ann = Browser.of(this.address, ANN);
        this.ann.get("POST", "/api/workspaces", json(Map.of("name", "team")));
        this.flow = this.ann.get("POST", "/api/flows?workspace=team", json(Map.of("name", "of the team", "yaml", YAML))).path("id").asString();
        this.run = this.ann.get("POST", "/api/flows/" + this.flow + "/activations", json(Map.of("yaml", YAML, "inputs", Map.of()))).path("id").asString();
        while (this.ann.get("GET", "/api/activations/" + this.run, "").at("/activation/state").asString().matches("QUEUED|RUNNING"))
            Thread.sleep(20);
        this.add(CYD, "ADMIN");
        this.add(DAN, "VIEWER");
        this.add(FAY, "OPERATOR");
        this.add(IRA, "CALLER");
    }

    @AfterEach
    void forgetIt() throws Exception
    {
        this.ann.ask("DELETE", "/api/flows/" + this.flow, "");
        this.ann.ask("DELETE", "/api/workspaces/team", "");
        this.ann.close();
    }

    /** Kubernetes and Prometheus can't sign in. */
    @Test
    void whatWatchesTheServerNeedsNoLogin() throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            for (var path : List.of("/health/ready", "/metrics"))
                assertEquals(200, client.send(HttpRequest.newBuilder(URI.create(this.management + path)).build(), BodyHandlers.discarding()).statusCode(), path);
        }
    }

    @Test
    void aWorkspaceOfTheConfigurationIsForWhoWasGivenARole() throws Exception
    {
        assertEquals(List.of("default", "ours", "team"), this.ann.get("GET", "/api/workspaces", "").valueStream().map(one -> one.path("id").asString()).toList());
        assertEquals("ours", this.ann.get("GET", "/api/flows?workspace=ours", "").at("/items/0/name").asString());
        try (var dan = Browser.of(this.address, DAN)) {
            assertEquals(404, dan.ask("GET", "/api/workspaces/ours", "").statusCode());
        }
    }

    @Test
    void eachEndpointTakesARole() throws Exception
    {
        var flow = "/api/flows/" + this.flow;
        var run = "/api/activations/" + this.run;
        var when = json(Map.of("when", Map.of("kind", "every", "many", 1, "unit", "DAYS"), "inputs", Map.of(), "isOn", false));
        var api = json(Map.of("result", "said", "isOn", true));
        /* What removes something comes last */
        var endpoints = List.of(
            new Endpoint(Takes.NOTHING, "GET /logout", "/logout", ""),
            new Endpoint(Takes.NOTHING, "GET /api/me", "/api/me", ""),
            new Endpoint(Takes.ANY_ROLE, "PUT /api/me/preferences", "/api/me/preferences", json(Map.of("theme", "graphite", "isDark", false, "pageSize", 25))),
            new Endpoint(Takes.ANY_ROLE, "GET /api/map", "/api/map", ""),
            new Endpoint(Takes.ANY_ROLE, "GET /api/blueprints", "/api/blueprints", ""),
            new Endpoint(Takes.ANY_ROLE, "GET /api/variables", "/api/variables", ""),
            new Endpoint(Takes.ANY_ROLE, "GET /api/workspaces", "/api/workspaces", ""),
            new Endpoint(Takes.TO_CHAT, "POST /api/chats", "/api/chats", ""),
            new Endpoint(Takes.TO_CHAT, "GET /api/chats/{id}/messages", "/api/chats/nope/messages", ""),
            new Endpoint(Takes.TO_CHAT, "POST /api/chats/{id}/messages", "/api/chats/nope/messages", json(Map.of("text", "Hello", "workspace", "team"))),
            new Endpoint(Takes.TO_CHAT, "DELETE /api/chats/{id}/answer", "/api/chats/nope/answer", ""),
            new Endpoint(Takes.TO_CHAT, "PUT /api/chats/{id}/asks/{ask}", "/api/chats/nope/asks/nope", json(Map.of("reply", "YES"))),
            new Endpoint(Takes.ANY_ROLE, "GET /api/keys", "/api/keys", ""),
            new Endpoint(Takes.ANY_ROLE, "POST /api/keys", "/api/keys", json(Map.of("name", "one", "role", "ADMIN", "days", 0))),
            new Endpoint(Takes.ANY_ROLE, "DELETE /api/keys/{id}", "/api/keys/nope", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/workspaces/{id}", "/api/workspaces/team", ""),
            new Endpoint(Takes.TO_LOOK, "POST /api/workspaces/{id}/check", "/api/workspaces/team/check", json(Map.of("yaml", ""))),
            new Endpoint(Takes.TO_LOOK, "GET /api/modules", "/api/modules?workspace=team", ""),
            new Endpoint(Takes.TO_LOOK, "POST /api/check", "/api/check?workspace=team", TEXT),
            new Endpoint(Takes.TO_LOOK, "POST /api/java", "/api/java?workspace=team", json(Map.of("yaml", YAML, "name", "f"))),
            new Endpoint(Takes.TO_LOOK, "POST /api/inside", "/api/inside?workspace=team", json(Map.of("yaml", YAML, "step", "a"))),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows", "/api/flows?workspace=team", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/{id}", flow, ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/named/{name}", "/api/flows/named/of%20the%20team", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/{id}/versions", flow + "/versions", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/{id}/versions/{version}", flow + "/versions/1", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/{id}/metrics", flow + "/metrics", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/{id}/going", flow + "/going", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/{id}/schedule", flow + "/schedule", ""),
            new Endpoint(Takes.TO_LOOK, "POST /api/flows/{id}/schedule/check", flow + "/schedule/check", when),
            new Endpoint(Takes.TO_LOOK, "GET /api/activations", "/api/activations?flow=" + this.flow, ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/activations", "/api/activations?workspace=team", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/activations/{id}", run, ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/activations/{id}/measures", run + "/measures", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/activations/{id}/news", run + "/news", ""),
            new Endpoint(Takes.TO_CHANGE, "PUT /api/workspaces/{id}", "/api/workspaces/team", json(Map.of("version", 0, "name", "team", "description", "", "yaml", ""))),
            new Endpoint(Takes.TO_CHANGE, "GET /api/workspaces/{id}/members", "/api/workspaces/team/members", ""),
            new Endpoint(Takes.TO_CHANGE, "POST /api/flows", "/api/flows?workspace=team", json(Map.of("name", "one!", "yaml", YAML))),
            new Endpoint(Takes.TO_CHANGE, "PUT /api/flows/{id}", flow, json(Map.of("version", 0, "yaml", YAML))),
            new Endpoint(Takes.TO_CHANGE, "PUT /api/flows/{id}/layout", flow + "/layout", "{}"),
            new Endpoint(Takes.TO_CHANGE, "PUT /api/flows/{id}/title", flow + "/title", json(Map.of("title", "Of the team"))),
            new Endpoint(Takes.TO_CHANGE, "PUT /api/flows/{id}/workspace", flow + "/workspace", json(Map.of("workspace", "team"))),
            new Endpoint(Takes.TO_RUN, "POST /api/flows/{id}/stop", flow + "/stop", ""),
            new Endpoint(Takes.TO_RUN, "PUT /api/flows/{id}/schedule", flow + "/schedule", when),
            new Endpoint(Takes.TO_RUN, "DELETE /api/flows/{id}/schedule", flow + "/schedule", ""),
            new Endpoint(Takes.TO_LOOK, "GET /api/flows/{id}/endpoint", flow + "/endpoint", ""),
            new Endpoint(Takes.TO_LOOK, "POST /api/flows/{id}/endpoint/check", flow + "/endpoint/check", api),
            new Endpoint(Takes.TO_RUN, "PUT /api/flows/{id}/endpoint", flow + "/endpoint", api),
            new Endpoint(Takes.TO_CALL, "POST /api/flows/run/{id}", "/api/flows/run/" + this.flow, "{}"),
            new Endpoint(Takes.TO_CALL, "GET /api/flows/run/{id}", "/api/flows/run/nope", ""),
            new Endpoint(Takes.TO_CALL, "PUT /api/flows/run/{id}", "/api/flows/run/nope", "{}"),
            new Endpoint(Takes.TO_CALL, "PATCH /api/flows/run/{id}", "/api/flows/run/nope", "{}"),
            new Endpoint(Takes.TO_CALL, "DELETE /api/flows/run/{id}", "/api/flows/run/nope", ""),
            new Endpoint(Takes.TO_RUN, "DELETE /api/flows/{id}/endpoint", flow + "/endpoint", ""),
            new Endpoint(Takes.TO_RUN, "POST /api/activations/{id}/stop", run + "/stop", ""),
            new Endpoint(Takes.TO_RUN, "PUT /api/activations/{id}/pace", run + "/pace", json(Map.of("step", "a", "pace", "WAIT"))),
            new Endpoint(Takes.TO_RUN, "POST /api/flows/{id}/activations", flow + "/activations", json(Map.of("yaml", YAML, "inputs", Map.of()))),
            new Endpoint(Takes.TO_CHANGE, "DELETE /api/flows/{id}", flow, ""),
            new Endpoint(Takes.ADMIN, "GET /api/users", "/api/users", ""),
            new Endpoint(Takes.ADMIN, "PUT /api/users/{id}/role", "/api/users/" + this.idOf(EVE) + "/role", json(Map.of("role", "VIEWER"))),
            new Endpoint(Takes.ADMIN, "DELETE /api/users/{id}/role", "/api/users/" + this.idOf(EVE) + "/role", ""),
            new Endpoint(Takes.ADMIN, "GET /api/scheduler", "/api/scheduler", ""),
            new Endpoint(Takes.ADMIN, "PUT /api/scheduler", "/api/scheduler", json(Map.of("manual", 2, "scheduled", 2))),
            new Endpoint(Takes.ADMIN, "POST /api/workspaces", "/api/workspaces", json(Map.of("name", "!"))),
            new Endpoint(Takes.ADMIN, "GET /api/workspaces/{id}/people", "/api/workspaces/team/people", ""),
            new Endpoint(Takes.ADMIN, "PUT /api/workspaces/{id}/members/{person}", "/api/workspaces/team/members/" + this.idOf(CYD), json(Map.of("role", "ADMIN"))),
            new Endpoint(Takes.ADMIN, "DELETE /api/workspaces/{id}/members/{person}", "/api/workspaces/team/members/" + this.idOf(CYD), ""),
            new Endpoint(Takes.ADMIN, "DELETE /api/workspaces/{id}", "/api/workspaces/team", "")
        );
        assertEquals(inTheCode(), new TreeSet<>(endpoints.stream().map(Endpoint::path).toList()), "one that is added is tried here too");

        try (var nobody = Browser.ofNobody(this.address); var eve = Browser.of(this.address, EVE); var bob = Browser.of(this.address, BOB); var dan = Browser.of(this.address, DAN); var fay = Browser.of(this.address, FAY); var cyd = Browser.of(this.address, CYD); var ira = Browser.of(this.address, IRA)) {
            for (var endpoint : endpoints)
            {
                var takes = endpoint.takes();
                assertAnswers(takes == Takes.NOTHING && !endpoint.asked().equals("/api/me") ? 0 : 499, nobody, endpoint);
                assertAnswers(takes == Takes.NOTHING ? 0 : 403, eve, endpoint);
                assertAnswers(switch (takes) {
                    case NOTHING, ANY_ROLE, TO_CHAT -> 0;
                    case TO_CALL, TO_LOOK, TO_RUN, TO_CHANGE -> 404;
                    case ADMIN -> 403;
                }, bob, endpoint);
                assertAnswers(switch (takes) {
                    case NOTHING, ANY_ROLE, TO_CALL -> 0;
                    case TO_CHAT, TO_LOOK, TO_RUN, TO_CHANGE, ADMIN -> 403;
                }, ira, endpoint);
                assertAnswers(switch (takes) {
                    case NOTHING, ANY_ROLE, TO_CALL, TO_CHAT, TO_LOOK -> 0;
                    case TO_RUN, TO_CHANGE, ADMIN -> 403;
                }, dan, endpoint);
                assertAnswers(switch (takes) {
                    case NOTHING, ANY_ROLE, TO_CALL, TO_CHAT, TO_LOOK, TO_RUN -> 0;
                    case TO_CHANGE, ADMIN -> 403;
                }, fay, endpoint);
                assertAnswers(takes == Takes.ADMIN ? 403 : 0, cyd, endpoint);
                assertAnswers(0, this.ann, endpoint);
                /* It ended their sessions */
                if (endpoint.path().equals("GET /logout"))
                    for (var one : Map.of(eve, EVE, bob, BOB, dan, DAN, fay, FAY, cyd, CYD, ira, IRA, this.ann, ANN).entrySet())
                        one.getKey().signIn(one.getValue());
            }
        }
    }

    @Test
    void whoeverIsNotSignedInGoesToTheProviderAndComesBack() throws Exception
    {
        try (var browser = Browser.ofNobody(this.address)) {
            var sent = browser.go("/flows?name=x");
            assertEquals(302, sent.statusCode());
            assertTrue(sent.headers().firstValue("Location").orElseThrow().startsWith(this.provider + "/authorize?"), sent.toString());
            assertEquals(499, browser.ask("GET", "/api/me", "").statusCode(), "its script can't go there");
            assertEquals(404, browser.go("/partner/shop/").statusCode(), "the demo is off");
            assertEquals(404, browser.go("/demo/").statusCode(), "the demo is off");
            assertEquals(404, browser.ask("POST", "/demo/chat/orders", "{\"text\": \"Hello\"}").statusCode(), "the demo is off");

            browser.signIn(BOB);
            var me = browser.get("GET", "/api/me", "");
            assertEquals("{\"isLogin\":true,\"name\":\"Bob\",\"email\":\"bob@example.com\",\"isAdmin\":false,\"mayChat\":true,\"roles\":{\"default\":\"VIEWER\"},\"home\":\"default\"}", withoutTheRest(me));

            var out = browser.go("/logout").headers().firstValue("Location").orElseThrow();
            assertTrue(out.startsWith(this.provider + "/end?id_token_hint="), out);
            assertTrue(out.endsWith("&client_id=playground&post_logout_redirect_uri=" + URLEncoder.encode(this.address.resolve("/logout").toString(), StandardCharsets.UTF_8)), out);
            assertEquals(499, browser.ask("GET", "/api/me", "").statusCode());
            assertTrue(browser.go("/logout").body().contains("You are signed out"));
        }
    }

    /* What the page keeps in a browser is by the id, which stays */
    @Test
    void eachPersonHasTheirOwnPreferences() throws Exception
    {
        /* Nobody else has preferences: the other tests share the database */
        var hal = new Someone("11", "Hal", "hal@example.com", true, List.of("staff"));
        var chosen = json(new Preferences("fjord", true, 100, Optional.of("httpie")));
        try (var there = Browser.of(this.address, hal); var elsewhere = Browser.of(this.address, hal); var bob = Browser.of(this.address, BOB)) {
            assertTrue(there.get("GET", "/api/me", "").path("preferences").isNull());
            var bobs = bob.get("GET", "/api/me", "");
            assertEquals(204, there.ask("PUT", "/api/me/preferences", chosen).statusCode());
            assertEquals(Formats.JSON.readTree(chosen), elsewhere.get("GET", "/api/me", "").path("preferences"));
            assertEquals(there.get("GET", "/api/me", "").path("id"), elsewhere.get("GET", "/api/me", "").path("id"));
            assertEquals(bobs, bob.get("GET", "/api/me", ""));
            assertFalse(bobs.path("id").equals(there.get("GET", "/api/me", "").path("id")));
            for (var wrong : List.of("{}", json(new Preferences("<b>", true, 100, Optional.empty())), json(new Preferences("fjord", true, 100, Optional.of("a b"))), json(new Preferences("x".repeat(41), true, 100, Optional.empty()))))
                assertEquals(400, there.ask("PUT", "/api/me/preferences", wrong).statusCode(), wrong);
        }
        assertEquals(403, this.statusOf(keyOf(this.ann, Map.of("name", "prefers", "role", "ADMIN", "days", 1)), "PUT", "/api/me/preferences", chosen));
    }

    /* A browser can show a page that it kept, and doesn't follow a script to the provider: without its script, the page would stay blank */
    @Test
    void theFilesOfThePageNeedNoSession() throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            for (var cookie : List.of("another=one", "q_session=over"))
            {
                var statuses = new ArrayList<Integer>();
                for (var path : List.of("/flows", "/assets/index.js", "/favicon.svg"))
                    statuses.add(client.send(HttpRequest.newBuilder(this.address.resolve(path)).header("Cookie", cookie).build(), BodyHandlers.discarding()).statusCode());
                assertEquals(List.of(302, 404, 404), statuses, cookie + ": the tests have no page, so its files aren't found");
            }
        }
    }

    /* quarkus.oidc has an agents and a files too, and Quarkus would look for these names anywhere in an address */
    @Test
    void aWorkspaceNamedAgentsOrFilesOpens() throws Exception
    {
        try (var nobody = Browser.ofNobody(this.address)) {
            for (var name : List.of("agents", "files"))
            {
                assertEquals(404, this.ann.ask("GET", "/api/workspaces/" + name, "").statusCode(), name + ": she is signed in, and there is none");
                assertEquals(499, nobody.ask("GET", "/api/workspaces/" + name, "").statusCode(), name);
                assertEquals(302, nobody.go("/workspaces/" + name).statusCode(), name);
            }
        }
    }

    /* A page that comes back asks for several things at once, and loads again if one of them is refused */
    @Test
    void aSessionGoesOnOnceItsTokenExpired() throws Exception
    {
        try (var browser = Browser.of(this.address, GIL); var asks = Executors.newVirtualThreadPerTaskExecutor()) {
            assertTrue(browser.sessionLasts().compareTo(Duration.ofDays(1)) >= 0, browser.sessionLasts().toString());
            Thread.sleep(FakeProvider.BRIEFLY.plusSeconds(1));
            var answers = asks.invokeAll(Collections.nCopies(6, () -> browser.ask("GET", "/api/me", "").statusCode()));
            assertEquals(Collections.nCopies(6, 200), answers.stream().map(Future::resultNow).toList());
        }
    }

    @Test
    void anEmailGivesARoleOnlyIfItWasChecked() throws Exception
    {
        try (var boss = Browser.of(this.address, new Someone("6", "Boss", "boss@example.com", true, List.of())); var other = Browser.of(this.address, new Someone("7", "Not the boss", "boss@example.com", false, List.of()))) {
            assertTrue(boss.get("GET", "/api/me", "").path("isAdmin").asBoolean());
            assertFalse(other.get("GET", "/api/me", "").path("isAdmin").asBoolean());
        }
    }

    @Test
    void aMemberSeesTheirWorkspacesUntilTheyLeave() throws Exception
    {
        try (var dan = Browser.of(this.address, DAN); var cyd = Browser.of(this.address, CYD)) {
            assertEquals(List.of("team"), dan.get("GET", "/api/workspaces", "").valueStream().map(one -> one.path("id").asString()).toList());
            assertEquals(List.of("Cyd ADMIN", "Dan VIEWER", "Fay OPERATOR", "Ira CALLER"), cyd.get("GET", "/api/workspaces/team/members", "").valueStream().map(one -> one.path("name").asString() + " " + one.path("role").asString()).toList());
            assertEquals(404, cyd.ask("PUT", "/api/flows/" + this.flow + "/workspace", json(Map.of("workspace", "default"))).statusCode(), "it takes a role in both");

            assertEquals(204, this.ann.ask("DELETE", "/api/workspaces/team/members/" + this.idOf(DAN), "").statusCode());
            assertEquals(403, dan.ask("GET", "/api/flows/" + this.flow, "").statusCode());
            assertEquals(404, this.ann.ask("PUT", "/api/workspaces/team/members/nope", json(Map.of("role", "VIEWER"))).statusCode());
        }
    }

    /* A text can read any secret, and send it anywhere */
    @Test
    void anOperatorOnlyRunsWhatIsSaved() throws Exception
    {
        try (var fay = Browser.of(this.address, FAY)) {
            var asked = "/api/flows/" + this.flow + "/activations";
            assertEquals(200, fay.ask("POST", asked, json(Map.of("yaml", YAML, "inputs", Map.of()))).statusCode());
            var other = fay.ask("POST", asked, json(Map.of("yaml", YAML.replace("one", "two"), "inputs", Map.of())));
            assertEquals(403, other.statusCode());
            assertTells("Only the last saved version can be run by an operator", other.body());
        }
        assertTells("Only the last saved version can be run by an operator", this.call(FAY, "run", Map.of("id", this.flow, "yaml", YAML.replace("one", "two"))));
        assertTells("\"state\":\"", this.call(FAY, "run", Map.of("id", this.flow)));
        assertTells("You can run what is in the workspace team, but not change it", this.call(FAY, "saveFlow", Map.of("id", this.flow, "version", 1, "yaml", YAML)));
    }

    @Test
    void aRoleThatAnAdminGivesCountsAtOnce() throws Exception
    {
        try (var eve = Browser.of(this.address, EVE)) {
            assertEquals(403, eve.ask("GET", "/api/workspaces", "").statusCode());
            var role = "/api/users/" + this.idOf(EVE) + "/role";
            assertEquals(204, this.ann.ask("PUT", role, json(Map.of("role", "OPERATOR"))).statusCode());
            assertEquals("{\"default\":\"OPERATOR\"}", eve.get("GET", "/api/me", "").path("roles").toString());
            assertEquals(204, this.ann.ask("DELETE", role, "").statusCode());
            assertEquals(403, eve.ask("GET", "/api/workspaces", "").statusCode());
        }
        var ann = this.ann.get("GET", "/api/users", "").valueStream().filter(user -> user.path("isYou").asBoolean()).findFirst().orElseThrow();
        assertEquals("Ann ADMIN", ann.path("name").asString() + " " + ann.path("role").asString());
        assertEquals(409, this.ann.ask("PUT", "/api/users/" + ann.path("id").asString() + "/role", json(Map.of("role", "VIEWER"))).statusCode());
    }

    @Test
    void aKeyDoesWhatItsOwnerMayWithinWhatItAllows() throws Exception
    {
        try (var cyd = Browser.of(this.address, CYD)) {
            var looks = keyOf(cyd, Map.of("name", "looks", "role", "VIEWER", "days", 1));
            var runs = keyOf(cyd, Map.of("name", "runs", "role", "OPERATOR", "workspace", "team", "days", 30));
            var one = "/api/flows/" + this.flow;
            assertEquals(200, this.statusOf(looks, "GET", one, ""));
            assertEquals(403, this.statusOf(looks, "POST", one + "/stop", ""));
            assertEquals(204, this.statusOf(runs, "POST", one + "/stop", ""));
            assertEquals(200, this.statusOf(runs, "POST", one + "/activations", "{}"), "what is saved");
            assertEquals(403, this.statusOf(runs, "PUT", one + "/title", json(Map.of("title", "Other"))));
            assertEquals(404, cyd.ask("POST", "/api/keys", json(Map.of("name", "other", "role", "VIEWER", "workspace", "default", "days", 1))).statusCode(), "they can't see it");

            /* Agents bring them too */
            assertTells("of the team", call(Map.of("X-API-Key", looks), "flow", Map.of("id", this.flow)));
            assertTells("You can only look at the workspace team", call(Map.of("X-API-Key", looks), "run", Map.of("id", this.flow)));
            assertEquals(401, this.initialize(Optional.empty(), Map.of("X-API-Key", "nflow_nope")).statusCode());

            var listed = cyd.get("GET", "/api/keys", "");
            assertEquals(365, listed.path("longest").asInt());
            assertFalse(listed.toString().contains(looks), "it's told once");
            var id = listed.path("keys").valueStream().filter(key -> key.path("name").asString().equals("looks")).findFirst().orElseThrow().path("id").asString();
            try (var dan = Browser.of(this.address, DAN)) {
                assertEquals(0, dan.get("GET", "/api/keys", "").path("keys").size());
                assertEquals(403, dan.ask("GET", "/api/keys?all=true", "").statusCode());
                assertEquals(404, dan.ask("DELETE", "/api/keys/" + id, "").statusCode());
            }
            assertTrue(this.ann.get("GET", "/api/keys?all=true", "").path("keys").size() >= 2);
            assertEquals(204, this.ann.ask("DELETE", "/api/keys/" + id, "").statusCode());
            assertEquals(401, this.statusOf(looks, "GET", one, ""));

            assertEquals(204, this.ann.ask("DELETE", "/api/workspaces/team/members/" + this.idOf(CYD), "").statusCode());
            assertEquals(403, this.statusOf(runs, "GET", one, ""), "its owner has nothing left there");
        }
    }

    /* What a program that leaks its key gives away: the answers of the APIs, and nothing on what makes them */
    @Test
    void aKeyCanBeForCallsOnly() throws Exception
    {
        assertEquals(200, this.ann.ask("PUT", "/api/flows/" + this.flow + "/endpoint", json(Map.of("result", "said", "format", "TEXT", "isOn", true))).statusCode());
        var call = "/api/flows/run/" + this.flow;
        var key = keyOf(this.ann, Map.of("name", "calls", "role", "CALLER", "workspace", "team", "days", 1));
        assertEquals("one", this.askWith(key, "POST", call, "{}").body());
        assertEquals(401, this.statusOf("nflow_nope", "POST", call, "{}"));
        for (var path : List.of("/api/flows/" + this.flow, "/api/flows?workspace=team", "/api/activations?workspace=team", "/api/modules?workspace=team"))
            assertTells("You can only call the APIs of the workspace team", this.askWith(key, "GET", path, "").body());
        assertTells("You can only call the APIs of the workspace team", call(Map.of("X-API-Key", key), "run", Map.of("id", this.flow)));
        assertEquals("[]", Formats.JSON.readTree(this.askWith(key, "GET", "/api/workspaces", "").body()).path("payload").toString());

        assertEquals("one", this.askWith(keyOf(this.ann, Map.of("name", "looks", "role", "VIEWER", "days", 1)), "POST", call, "{}").body(), "a role has what the lower ones have");
        assertEquals(404, this.statusOf(keyOf(this.ann, Map.of("name", "elsewhere", "role", "CALLER", "workspace", "ours", "days", 1)), "POST", call, "{}"));
        try (var ira = Browser.of(this.address, IRA)) {
            assertEquals("{\"isLogin\":true,\"name\":\"Ira\",\"email\":\"ira@example.com\",\"isAdmin\":false,\"mayChat\":false,\"roles\":{\"team\":\"CALLER\"},\"home\":null}", withoutTheRest(ira.get("GET", "/api/me", "")));
        }
    }

    /* The assistant may do all that its person may, and so may another key */
    @Test
    void aKeyDoesNotGetMoreThanItHas() throws Exception
    {
        var key = keyOf(this.ann, Map.of("name", "all", "role", "ADMIN", "days", 1));
        assertEquals(200, this.statusOf(key, "PUT", "/api/flows/" + this.flow, json(Map.of("version", 1, "yaml", YAML))));
        for (var asked : List.of("POST /api/chats", "GET /api/keys", "POST /api/keys", "GET /api/users", "POST /api/workspaces", "DELETE /api/workspaces/team"))
            assertEquals(403, this.statusOf(key, asked.split(" ")[0], asked.split(" ")[1], asked.startsWith("POST") ? json(Map.of("name", "one", "role", "VIEWER", "days", 1)) : ""), asked);
        assertFalse(this.meOf(key).path("isAdmin").asBoolean());
    }

    @Test
    void anAgentBringsATokenThatIsForThisApplication() throws Exception
    {
        var refused = this.initialize(Optional.empty());
        assertEquals(401, refused.statusCode());
        var metadata = this.address.resolve("/.well-known/oauth-protected-resource/mcp").toString();
        assertTrue(refused.headers().firstValue("WWW-Authenticate").orElseThrow().contains("resource_metadata=\"" + metadata + "\""), refused.headers().toString());
        try (var nobody = Browser.ofNobody(this.address)) {
            var told = Formats.JSON.readTree(nobody.go(metadata).body());
            assertEquals(this.address.resolve("/mcp").toString(), told.path("resource").asString());
            assertEquals(this.provider, told.at("/authorization_servers/0").asString());
        }
        assertEquals(401, this.initialize(Optional.of(this.tokenOf(ANN, "another-application"))).statusCode());
        assertEquals(403, this.initialize(Optional.of(this.tokenOf(EVE, FakeProvider.CLIENT))).statusCode());

        assertTells("of the team", this.call(DAN, "flow", Map.of("id", this.flow)));
        assertTells("You can only look at the workspace team", this.call(DAN, "saveFlow", Map.of("id", this.flow, "version", 1, "yaml", YAML)));
        assertTells("It doesn't exist", this.call(BOB, "flow", Map.of("id", this.flow)));
        assertTells("\"version\":2", this.call(CYD, "saveFlow", Map.of("id", this.flow, "version", 1, "yaml", YAML)));
    }

    /* The assistant has no login: it's for whoever has the chat open */
    @Test
    void theAssistantMayDoWhatThePersonOfTheChatMay() throws Exception
    {
        QuarkusMock.installMockForType(pass -> (_, page) -> {
            for (var tool : List.of("flow", "saveFlow"))
                page.accept(new Said.Text(call(Map.of(Assistant.PASS, pass), tool, tool.equals("flow") ? Map.of("id", this.flow) : Map.of("id", this.flow, "version", 1, "yaml", YAML)) + "\n"));
            page.accept(new Said.Text(this.address.resolve("/api/me").toString() + " " + this.statusWith(pass)));
        }, Assistant.class);
        try (var dan = Browser.of(this.address, DAN); var cyd = Browser.of(this.address, CYD)) {
            var chat = "/api/chats/" + dan.get("POST", "/api/chats", "").path("id").asString();
            var answer = Thread.startVirtualThread(() -> assertEquals(200, sayTo(dan, chat)));
            var ask = this.askOf(dan, chat);
            assertEquals(404, cyd.ask("GET", chat + "/messages", "").statusCode(), "it isn't theirs");
            assertEquals(409, cyd.ask("PUT", chat + "/asks/" + ask, json(Map.of("reply", "YES"))).statusCode());
            assertEquals(200, dan.ask("PUT", chat + "/asks/" + ask, json(Map.of("reply", "YES"))).statusCode());
            answer.join();
            var said = dan.ask("GET", chat + "/messages", "").body();
            assertTrue(said.contains("of the team"), said);
            assertTrue(said.contains("You can only look at the workspace team"), said);
            assertTrue(said.contains("/api/me 499"), "its pass is for the tools only: " + said);
        }
        var forged = this.initialize(Optional.empty(), Map.of(Assistant.PASS, "nope:nope"));
        assertEquals(401, forged.statusCode());
    }

    private static int sayTo(Browser browser, String chat)
    {
        try {
            return browser.ask("POST", chat + "/messages", json(Map.of("text", "Save it", "workspace", "team"))).statusCode();
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** What the assistant waits for in a chat, once it does. */
    private String askOf(Browser browser, String chat) throws Exception
    {
        /* Until the question is there, the chat has nothing to follow */
        for (int i = 0; i < 100; i++)
        {
            var ask = browser.lines(chat + "/messages").map(Formats.JSON::readTree).filter(said -> said.path("kind").asString().equals("ask")).findFirst();
            if (ask.isPresent())
                return ask.get().path("id").asString();
            Thread.sleep(50);
        }
        throw new AssertionError("Nothing was asked");
    }

    private static String keyOf(Browser browser, Map<String, Object> wanted) throws Exception
    {
        return browser.get("POST", "/api/keys", json(wanted)).path("text").asString();
    }

    private JsonNode meOf(String key) throws Exception
    {
        return Formats.JSON.readTree(this.askWith(key, "GET", "/api/me", "").body()).path("payload");
    }

    private int statusOf(String key, String method, String path, String body) throws Exception
    {
        return this.askWith(key, method, path, body).statusCode();
    }

    /** As a script does, without a session. */
    private HttpResponse<String> askWith(String key, String method, String path, String body) throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(this.address.resolve(path)).header("X-API-Key", key).header("Content-Type", "application/json").method(method, BodyPublishers.ofString(body)).build();
            return client.send(request, BodyHandlers.ofString());
        }
    }

    private int statusWith(String pass) throws IOException, InterruptedException
    {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(this.address.resolve("/api/me")).header("X-Requested-With", "JavaScript").header(Assistant.PASS, pass).build();
            return client.send(request, BodyHandlers.discarding()).statusCode();
        }
    }

    private void add(Someone someone, String role) throws Exception
    {
        /* They signed in at least once */
        Browser.of(this.address, someone).close();
        assertEquals(204, this.ann.ask("PUT", "/api/workspaces/team/members/" + this.idOf(someone), json(Map.of("role", role))).statusCode());
    }

    private String idOf(Someone someone) throws Exception
    {
        return this.ann.get("GET", "/api/workspaces/team/people?like=" + someone.email().toUpperCase(), "").at("/0/id").asString();
    }

    private static void assertTells(String part, String told)
    {
        assertTrue(told.contains(part), told);
    }

    private String call(Someone someone, String tool, Map<String, Object> given) throws Exception
    {
        return call(Map.of("Authorization", "Bearer " + this.tokenOf(someone, FakeProvider.CLIENT)), tool, given);
    }

    private static String call(Map<String, String> headers, String tool, Map<String, Object> given)
    {
        var client = McpAssured.newStreamableClient().setAdditionalHeaders(_ -> MultiMap.caseInsensitiveMultiMap().addAll(headers)).build().connect();
        try {
            var texts = new ArrayList<String>();
            client.when().toolsCall(tool, given, answer -> answer.content().forEach(content -> texts.add(content.asText().text()))).thenAssertResults();
            return String.join("\n", texts);
        }
        finally {
            client.disconnect();
        }
    }

    private String tokenOf(Someone someone, String audience) throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            var told = client.send(HttpRequest.newBuilder(URI.create(this.provider + "/agent?code=" + someone.code() + "&audience=" + audience)).build(), BodyHandlers.ofString());
            return Formats.JSON.readTree(told.body()).path("token").asString();
        }
    }

    private HttpResponse<String> initialize(Optional<String> token) throws Exception
    {
        return this.initialize(token, Map.of());
    }

    /** The first thing that an agent asks. */
    private HttpResponse<String> initialize(Optional<String> token, Map<String, String> headers) throws Exception
    {
        try (var client = HttpClient.newHttpClient()) {
            var body = json(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize", "params", Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of(), "clientInfo", Map.of("name", "t", "version", "1"))));
            var request = HttpRequest.newBuilder(this.address.resolve("/mcp")).header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream").POST(BodyPublishers.ofString(body));
            token.ifPresent(one -> request.header("Authorization", "Bearer " + one));
            headers.forEach(request::header);
            return client.send(request.build(), BodyHandlers.ofString());
        }
    }

    /** @param status 0 if they may: whether it can be done is something else */
    private static void assertAnswers(int status, Browser browser, Endpoint endpoint) throws Exception
    {
        var method = endpoint.path().substring(0, endpoint.path().indexOf(' '));
        var answer = browser.ask(method, endpoint.asked(), endpoint.body());
        var told = endpoint + " answers " + answer.statusCode() + " " + answer.body();
        if (status != 0)
            assertEquals(status, answer.statusCode(), told);
        else
            assertTrue(answer.statusCode() < 400 || List.of(400, 409).contains(answer.statusCode()) || endpoint.asked().contains("nope") && answer.statusCode() == 404 || method.equals("DELETE") && answer.statusCode() == 404, told);
    }

    private static TreeSet<String> inTheCode()
    {
        var paths = new TreeSet<String>();
        for (var bean : Arc.container().beanManager().getBeans(Object.class, Any.Literal.INSTANCE))
        {
            var type = bean.getBeanClass();
            /* The samples read and write the demo without signing in */
            if (!type.getName().startsWith("com.noleme.flow.playground.") || !type.isAnnotationPresent(Path.class) || type.getPackage().equals(PartnerResource.class.getPackage()))
                continue;
            for (var method : type.getDeclaredMethods())
                Arrays.stream(method.getAnnotations())
                    .flatMap(annotation -> Stream.ofNullable(annotation.annotationType().getAnnotation(HttpMethod.class)))
                    .forEach(verb -> paths.add(verb.value() + " /" + type.getAnnotation(Path.class).value() + Optional.ofNullable(method.getAnnotation(Path.class)).map(path -> "/" + path.value()).orElse("")));
        }
        return paths;
    }

    /** The id is another one each time, and the preferences may be from another test. */
    private static String withoutTheRest(JsonNode me)
    {
        return ((ObjectNode) me).without(List.of("id", "preferences")).toString();
    }

    private static String json(Object value)
    {
        return Formats.JSON.writeValueAsString(value);
    }

    /** What an endpoint takes. */
    private enum Takes { NOTHING, ANY_ROLE, TO_CALL, TO_CHAT, TO_LOOK, TO_RUN, TO_CHANGE, ADMIN }

    /** @param path the one of the code, and {@code asked} a request for it */
    private record Endpoint(Takes takes, String path, String asked, String body) {}

    public static final class WithLogin implements QuarkusTestProfile
    {
        @Override
        public List<TestResourceEntry> testResources()
        {
            return List.of(new TestResourceEntry(FakeProvider.class));
        }

        /* The demo gives everyone something. The other workspace is one that someone's own configuration describes */
        @Override
        public Map<String, String> getConfigOverrides()
        {
            return Map.of(
                /* However it is written */
                "playground.demo", "FALSE",
                "playground.workspaces.ours.name", "Ours",
                "playground.workspaces.ours.flows", "src/test/resources/flows/ours.yml"
            );
        }
    }
}
