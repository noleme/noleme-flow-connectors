package com.noleme.flow.playground.api;

import com.noleme.flow.playground.engine.activation.Activation;
import com.noleme.flow.playground.engine.activation.Activation.State;
import com.noleme.flow.playground.engine.workspace.Badge;
import com.noleme.flow.playground.engine.workspace.WorkspaceStore;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Workspaces, and the connections that their flows have. */
abstract class WorkspaceTests extends RunningPlayground
{
    private final WorkspaceStore workspaceStore = bean(WorkspaceStore.class);

    private static final String READS_A_STORE = """
        steps:
          at:   { type: s3.at, config: { bucket: orders, key: x } }
          read: { type: s3.read, in: at }
        """;

    @Test
    void tellsWhichConnectionsAFlowHas() throws Exception
    {
        this.check("steps: {}").body("payload.connections.name", equalTo(List.of("backup", "events", "folder", "shop", "store", "wikidata"))).body("payload.connections.scope", everyItem(equalTo("PROVISIONED")));
        this.check(READS_A_STORE).body("payload.problems[0].step", equalTo("read")).body("payload.problems[0].message", equalTo("there are several connections of the type s3: [backup, store]. Which one?"));
        this.check("connections:\n  store: { type: s3, config: { endpoint: nowhere, key: x } }\n" + READS_A_STORE.replace("s3.read,", "s3.read, connection: store,"))
            .body("payload.connections.find { it.name == 'store' }.scope", equalTo("FLOW"))
            .body("payload.connections.find { it.name == 'store' }.problems.setting", equalTo(List.of("key")))
            .body("payload.problems.message", equalTo(List.of("the connection store: key isn't one of the settings")));
        this.check("connections:\n  mine: { type: s3, config: { accessKey: { secret: NOPE }, secretKey: { secret: NOPE } } }\n" + READS_A_STORE.replace("s3.read,", "s3.read, connection: mine,"))
            .body("payload.problems.message", equalTo(List.of("the connection mine: there is no secret NOPE")));
        request().get("/api/modules").then().statusCode(200)
            .body("payload.findAll { it.connection != null }.name", equalTo(List.of("agent", "com.acme.doors", "files", "http", "jdbc", "kafka", "s3", "wikidata")))
            .body("payload.findAll { it.name != 'com.acme.doors' }.pictogram", everyItem(startsWith("M")))
            .body("payload.wrappers.flatten().wrapper", equalTo(List.of("resilience.limit", "resilience.breaker", "resilience.retry")))
            .body("payload.types.flatten().find { it.type == 's3.read' }.connection", equalTo("s3"))
            .body("payload.types.flatten().find { it.type == 's3.at' }.connection", equalTo(null))
        ;
    }

    /* The default workspace shares its connections with all, and another one hides them with its own */
    @Test
    void aFlowHasTheConnectionsOfItsWorkspace()
    {
        var other = this.workspace("connections:\n  store: { type: http, config: { base: 'http://localhost/' } }\n  mine: { type: jdbc, config: { url: 'jdbc:sqlite:x.db' } }\n");
        request().body(Map.of("yaml", "steps: {}")).post("/api/check?workspace={id}", other).then().statusCode(200)
            .body("payload.connections.name", equalTo(List.of("backup", "events", "folder", "shop", "store", "wikidata", "mine")))
            .body("payload.connections.scope", equalTo(List.of("PROVISIONED", "PROVISIONED", "PROVISIONED", "PROVISIONED", "WORKSPACE", "PROVISIONED", "WORKSPACE")));
        request().body(Map.of("yaml", READS_A_STORE)).post("/api/check?workspace={id}", other).then().body("payload.problems", equalTo(List.of()));
        this.check(READS_A_STORE).body("payload.problems.size()", equalTo(1)).body("payload.connections.scope", everyItem(equalTo("PROVISIONED")));

        /* What it would share, before it is saved */
        request().body(Map.of("yaml", "connections:\n  store: { type: s3, config: { nope: 1 } }\n")).post("/api/workspaces/{id}/check", other).then().statusCode(200)
            .body("payload.name", equalTo(List.of("backup", "events", "folder", "shop", "store", "wikidata"))).body("payload[4].problems.setting", equalTo(List.of("nope")));
        request().body(Map.of("yaml", "connections: {")).post("/api/workspaces/{id}/check", other).then().statusCode(400).body("status.message", containsString("Line "));
        request().body(Map.of("yaml", "steps: {}")).post("/api/check?workspace=nope").then().statusCode(404);

        var shared = "of-all-" + UUID.randomUUID();
        var before = request().get("/api/workspaces/default").then().extract().jsonPath();
        var edited = Map.of("version", before.getLong("payload.version"), "name", "Default", "description", "", "yaml", "connections:\n  " + shared + ": { type: http, config: {} }\n");
        request().body(edited).put("/api/workspaces/default").then().statusCode(200);
        try {
            request().body(Map.of("yaml", "steps: {}")).post("/api/check?workspace={id}", other).then().body("payload.connections.find { it.name == '" + shared + "' }.scope", equalTo("EVERYWHERE"));
        }
        finally {
            request().body(Map.of("version", before.getLong("payload.version") + 1, "name", "Default", "description", "", "yaml", "")).put("/api/workspaces/default").then().statusCode(200);
        }
    }

    @Test
    void aWorkspaceIsSavedMovedToAndDeleted()
    {
        var name = "Team " + UUID.randomUUID();
        var id = request().body(Map.of("name", name)).post("/api/workspaces").then().statusCode(200).body("payload.id", equalTo(name.toLowerCase().replace(' ', '-'))).extract().<String>path("payload.id");
        request().body(Map.of("name", name)).post("/api/workspaces").then().statusCode(409);
        request().body(Map.of("name", " ")).post("/api/workspaces").then().statusCode(400);
        request().get("/api/workspaces").then().body("payload[0].id", equalTo("default")).body("payload.id", hasItems(id));

        var edited = Map.of("version", 1, "name", "Renamed", "description", "Of a test", "yaml", "");
        request().body(edited).put("/api/workspaces/{id}", id).then().statusCode(200).body("payload.id", equalTo(id)).body("payload.name", equalTo("Renamed")).body("payload.version", equalTo(2)).body("payload.badge", equalTo(""));
        request().body(edited).put("/api/workspaces/{id}", id).then().statusCode(409);
        request().body(Map.of("version", 2, "name", "Renamed", "description", "", "yaml", "steps: { a: { type: b } }")).put("/api/workspaces/{id}", id).then().statusCode(400).body("status.message", equalTo("A workspace can only have connections, not steps"));
        request().body(Map.of("version", 2, "name", "Renamed", "description", "", "badge", "a b", "yaml", "")).put("/api/workspaces/{id}", id).then().statusCode(400);
        request().body(Map.of("version", 2, "name", "Renamed", "description", "", "badge", "truck:", "yaml", "")).put("/api/workspaces/{id}", id).then().statusCode(400);
        request().body(Map.of("version", 2, "name", "Renamed", "description", "", "badge", "truck:#fff", "yaml", "")).put("/api/workspaces/{id}", id).then().statusCode(400);
        request().body(Map.of("version", 2, "name", "Renamed", "description", "", "badge", "truck:teal", "yaml", "")).put("/api/workspaces/{id}", id).then().statusCode(200).body("payload.badge", equalTo("truck:teal"));
        request().get("/api/workspaces").then().body("payload.find { it.id == '" + id + "' }.badge", equalTo("truck:teal"));
        request().body(Map.of("version", 3, "name", "Renamed", "description", "", "badge", "truck", "yaml", "connections: { a: { type: files, config: { path: /tmp } }, b: { type: files } }")).put("/api/workspaces/{id}", id).then().statusCode(200);
        request().get("/api/workspaces").then().body("payload.find { it.id == '" + id + "' }.connections", equalTo(2));

        var flow = this.flow(SLOW);
        request().body(Map.of("workspace", id)).put("/api/flows/{id}/workspace", flow.id()).then().statusCode(204);
        request().body(Map.of("workspace", "nope")).put("/api/flows/{id}/workspace", flow.id()).then().statusCode(404);
        request().get("/api/flows?workspace={id}", id).then().body("payload.items.name", equalTo(List.of(flow.name().orElseThrow())));
        assertFalse(request().get("/api/flows").then().extract().<List<String>>path("payload.items.name").contains(flow.name().orElseThrow()));
        request().body(Map.of("name", flow.name().orElseThrow(), "yaml", "")).post("/api/flows").then().statusCode(409);
        var run = this.run(flow, SLOW, Map.of());
        request().get("/api/activations?workspace={id}", id).then().body("payload.items.id", equalTo(List.of(run)));
        assertFalse(request().get("/api/activations").then().extract().<List<String>>path("payload.items.id").contains(run));

        request().delete("/api/workspaces/{id}", id).then().statusCode(409).body("status.message", containsString("still has flows"));
        request().body(Map.of("workspace", "default")).put("/api/flows/{id}/workspace", flow.id()).then().statusCode(204);
        request().delete("/api/workspaces/{id}", id).then().statusCode(204);
        request().delete("/api/workspaces/{id}", id).then().statusCode(404);
        request().get("/api/flows?workspace={id}", id).then().statusCode(404).body("status.message", equalTo("There is no workspace " + id));
        request().delete("/api/workspaces/default").then().statusCode(409);
        this.scheduler.askToStop(run);
        this.awaitState(run, State.STOPPED);
    }

    @Test
    void onlyWhatTheDemoMadeIsForEveryone()
    {
        assertEquals(Set.of("demo", "open-data", "agents"), Set.copyOf(this.workspaceStore.demos()));
        request().get("/api/workspaces/demo").then().body("payload.isDemo", equalTo(true)).body("payload.flows", equalTo(6));
        request().get("/api/workspaces/{id}", this.workspace("")).then().body("payload.isDemo", equalTo(false));
        assertEquals(Optional.empty(), this.workspaces.provision("demo", "Demo", "", Badge.NONE, ""), "it's there since the start");
    }

    /* A flow of the default workspace is a step in any, with the connections of its own workspace */
    @Test
    void aFlowIsAStepWithinItsWorkspace()
    {
        var other = this.workspace("connections:\n  store: { type: http, config: { base: 'http://localhost/' } }\n");
        var ofAll = this.flow(READS_A_STORE.replace("s3.read,", "s3.read, connection: store,"));
        var ofOther = this.flows.create(other, "flow " + UUID.randomUUID(), TOTALS);
        var yaml = "steps: { a: { type: 'flows.%s' }, b: { type: 'flows.%s', config: { orders: 3 } } }".formatted(ofAll.name().orElseThrow(), ofOther.name().orElseThrow());
        request().body(Map.of("yaml", yaml)).post("/api/check?workspace={id}", other).then().body("payload.problems", equalTo(List.of()));
        this.check(yaml).body("payload.problems.message", equalTo(List.of("there is no type flows." + ofOther.name().orElseThrow())));
        request().get("/api/modules?workspace={id}", other).then().body("payload.last().types.type", hasItems("flows." + ofAll.name().orElseThrow(), "flows." + ofOther.name().orElseThrow()));

        var run = this.run(this.flows.create(other, "flow " + UUID.randomUUID(), yaml), yaml, Map.of());
        this.await(() -> this.state(run).isOver());
        /* It reached the store, where nothing has that name: the http connection of the other workspace isn't a store */
        assertTrue(this.activations.detail(run).flatMap(Activation.Detail::outcome).orElseThrow().path("problems").path(0).path("message").asString().contains("NoSuchKey"));
    }
}
