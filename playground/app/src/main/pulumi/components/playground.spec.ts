import * as pulumi from "@pulumi/pulumi";
import * as yaml from "yaml";
import {describe, expect, it} from "vitest";
import {PersistenceMode} from "./args/persistence-args";
import {PlaygroundArgs} from "./args/playground-args";
import {PlaygroundResource} from "./playground";

interface Made {
    type: string;
    name: string;
    inputs: any;
}

let made: Made[] = [];

/* What Pulumi wraps secrets in, on their way to the engine */
const SECRET = "4dabf18193072939515e22adb298388d";

pulumi.runtime.setMocks({
    newResource: args => {
        made.push({ type: args.type, name: args.name, inputs: args.inputs });
        return { id: args.name, state: { ...args.inputs, metadata: { ...args.inputs.metadata, name: args.inputs.metadata?.name ?? args.name, resourceVersion: "1" } } };
    },
    call: args => args.inputs,
});

const LOGIN: PlaygroundArgs["security"] = {
    enabled: true,
    oidc: { authServerUrl: "https://id.example.com/realms/team", clientId: "playground", credentials: { secret: "client-secret" } },
    roles: { admin: ["flow-admins", "ada@example.com"], viewer: ["*"] },
};
const ARGS: PlaygroundArgs = {
    namespace: "flows",
    environment: "test",
    security: LOGIN,
    persistence: { type: PersistenceMode.POSTGRESQL, host: "db.example.com", databaseName: "playground", username: "playground", password: "db-password" },
};
const SQLITE: PlaygroundArgs = { ...ARGS, persistence: { type: PersistenceMode.SQLITE } };

/** Waits for all the resources, which register once their inputs are known. Those that came before a refusal too: the next test would find them. */
async function deploy(args: PlaygroundArgs): Promise<void> {
    made = [];
    try {
        new PlaygroundResource("playground", args);
    }
    finally {
        for (let before = -1; before !== made.length; ) {
            before = made.length;
            await pulumi.runtime.disconnect();
            await new Promise(resolve => setTimeout(resolve, 20));
        }
    }
}

function all(kind: string): any[] {
    return made.filter(one => one.type.endsWith(`:${kind}`)).map(one => one.inputs);
}

function one(kind: string): any {
    expect(all(kind)).toHaveLength(1);
    return all(kind)[0];
}

function plain(value: any): any {
    return value?.[SECRET] ? value.value : value;
}

function secret(name: string): any {
    return plain(made.find(one => one.type.endsWith(":Secret") && one.name === name)?.inputs.stringData);
}

function settings(): any {
    return yaml.parse(plain(secret("playground-service-config-test")["application.yaml"]));
}

function pod(): any {
    return (all("Deployment")[0] ?? all("StatefulSet")[0]).spec.template.spec;
}

describe("the workload", () => {
    it("never has two pods with PostgreSQL, not even during an update", async () => {
        await deploy(ARGS);
        expect(one("Deployment").spec).toMatchObject({ replicas: 1, strategy: { type: "Recreate" } });
        expect(all("StatefulSet")).toEqual([]);
    });

    it("keeps the file of SQLite on a volume", async () => {
        await deploy({ ...SQLITE, persistence: { type: PersistenceMode.SQLITE, size: "5Gi" } });
        const { spec } = one("StatefulSet");
        expect(spec.replicas).toBe(1);
        expect(spec.volumeClaimTemplates[0].spec.resources.requests.storage).toBe("5Gi");
        expect(pod().containers[0].volumeMounts).toContainEqual({ name: spec.volumeClaimTemplates[0].metadata.name, mountPath: "/deployments/db" });
        expect(all("Deployment")).toEqual([]);
    });

    it("has no privilege, and writes nowhere but in its volumes", async () => {
        await deploy(ARGS);
        expect(pod()).toMatchObject({ automountServiceAccountToken: false, securityContext: { runAsNonRoot: true, seccompProfile: { type: "RuntimeDefault" } } });
        expect(pod().containers[0].securityContext).toEqual({ allowPrivilegeEscalation: false, readOnlyRootFilesystem: true, capabilities: { drop: ["ALL"] } });
        const writable = pod().containers[0].volumeMounts.filter((mount: any) => !mount.readOnly).map((mount: any) => mount.mountPath);
        expect(writable).toEqual(["/tmp", "/deployments/data"]);
    });

    it("mounts nothing that isn't a volume of the pod", async () => {
        await deploy({ ...SQLITE, secrets: { provisioned: { KEY: "value" } }, customModules: { existingClaimName: "modules" } });
        const volumes = [...pod().volumes, { name: "database" }].map((volume: any) => volume.name).sort();
        expect(pod().containers[0].volumeMounts.map((mount: any) => mount.name).sort()).toEqual(volumes);
    });

    it("is probed on the port that has no login", async () => {
        await deploy(ARGS);
        for (const probe of ["startupProbe", "readinessProbe", "livenessProbe"])
            expect(pod().containers[0][probe].httpGet.port).toBe("management");
    });

    it("restarts when its configuration changes", async () => {
        await deploy(ARGS);
        expect(one("Deployment").spec.template.metadata.annotations).toEqual({ "flow.noleme.com/config-resource-version": "1" });
    });

    it("runs the image that was released with the package, unless told otherwise", async () => {
        await deploy(ARGS);
        expect(pod().containers[0].image).toBe("noleme/flow-playground:0.0.0");
        await deploy({ ...ARGS, container: { imageOverride: "registry.example.com/playground", imageVersion: "1.2.3" } });
        expect(pod().containers[0].image).toBe("registry.example.com/playground:1.2.3");
    });

    it("keeps the data on the volume that it's given", async () => {
        await deploy({ ...ARGS, data: { pvc: { size: "1Gi" } } });
        expect(one("PersistentVolumeClaim").spec.resources.requests.storage).toBe("1Gi");
        expect(pod().volumes).toContainEqual({ name: "data", persistentVolumeClaim: { claimName: "playground-service-data-test", readOnly: false } });
        await expect(async () => deploy({ ...ARGS, data: {} })).rejects.toThrow("The volume data requires existingClaimName or pvc");
    });
});

describe("the configuration", () => {
    it("tells the app its database and its login", async () => {
        await deploy({ ...ARGS, persistence: { ...ARGS.persistence, parameters: { sslmode: "require" } } as PlaygroundArgs["persistence"] });
        const { playground, quarkus } = settings();
        expect(playground.database).toBe("postgresql");
        expect(quarkus.datasource.postgresql).toEqual({ username: "playground", password: "db-password", jdbc: { url: "jdbc:postgresql://db.example.com/playground?sslmode=require" } });
        expect(playground.login).toEqual({
            enabled: true, server: "https://id.example.com/realms/team", client: "playground", secret: "client-secret",
            roles: { admin: "flow-admins,ada@example.com", viewer: "*" },
        });
    });

    it("keeps names as they are, and what it was given", async () => {
        const config = { "history": { "max-runs": 10 }, connections: { myShop: { type: "jdbc", config: { initialSql: "select 1" } } } };
        const before = structuredClone(config);
        await deploy({ ...ARGS, config });
        expect(settings().playground).toMatchObject(before);
        expect(config).toEqual(before);
    });

    it("answers to the names of the ingress and of the Service, and to the assistant", async () => {
        await deploy({ ...ARGS, ingress: { host: "flows.example.com" }, hosts: ["other.example.com"] });
        expect(settings().playground.hosts.split(",")).toEqual([
            "localhost", "127.0.0.1", "playground-service-test", "playground-service-test.flows", "playground-service-test.flows.svc",
            "playground-service-test.flows.svc.cluster.local", "flows.example.com", "other.example.com",
        ]);
        expect(one("Service").metadata.name).toBe("playground-service-test");
        expect(settings().quarkus.http.proxy["proxy-address-forwarding"]).toBe(true);
    });

    it("lets the model of the assistant win over the one of the image", async () => {
        await deploy({ ...ARGS, config: { chat: { model: "ours" } } });
        expect(pod().containers[0].env).toContainEqual({ name: "PLAYGROUND_CHAT_MODEL", value: "ours" });
    });

    it("only has passwords in Secrets, which Pulumi encrypts", async () => {
        await deploy({ ...ARGS, secrets: { provisioned: { SHOP_PASSWORD: "shop-password" }, existingSecrets: ["others"] } });
        for (const one of made.filter(one => /password|client-secret/.test(JSON.stringify(one.inputs)))) {
            expect(one.type).toBe("kubernetes:core/v1:Secret");
            expect(one.inputs.stringData[SECRET]).toBeDefined();
        }
        expect(plain(secret("playground-service-secrets-test").SHOP_PASSWORD)).toBe("shop-password");
        expect(pod().volumes.find((volume: any) => volume.name === "secrets").projected.sources).toEqual([
            { secret: { name: "playground-service-secrets-test" } }, { secret: { name: "others" } },
        ]);
    });

    it.each<[string, Partial<PlaygroundArgs>]>([
        ["security is required", { security: undefined }],
        ["security.oidc is required", { security: { enabled: true } }],
        ["security.roles.admin is required", { security: { ...LOGIN, roles: { admin: [] } } }],
        ["use security instead", { config: { login: { enabled: false } } }],
        ["list the names in hosts instead", { config: { hosts: "flows.example.com" } }],
        ["Unsupported secrets.provisioned keys: a/b", { secrets: { provisioned: { "a/b": "value" } } }],
        ["Unsupported persistence type: MYSQL", { persistence: { type: "MYSQL" } as any }],
    ])("refuses what can't work: %s", async (message, args) => {
        await expect(async () => deploy({ ...ARGS, ...args })).rejects.toThrow(message);
    });

    it("runs without a login when that is written out", async () => {
        await deploy({ ...ARGS, security: { enabled: false } });
        expect(settings().playground.login).toEqual({ enabled: false });
    });
});

describe("what is around it", () => {
    it("is only made when asked for", async () => {
        await deploy(ARGS);
        expect(made.map(one => one.type.split(":").at(-1)).sort()).toEqual(["Deployment", "Playground", "Secret", "Service"]);
    });

    it("never opens the port without a login to the outside", async () => {
        await deploy({ ...ARGS, ingress: { host: "flows.example.com", className: "traefik", tlsSecretName: "flows-tls" } });
        const { spec } = one("Ingress");
        expect(spec.rules[0].http.paths.map((path: any) => path.backend.service.port)).toEqual([{ name: "http" }]);
        expect(spec.tls).toEqual([{ secretName: "flows-tls", hosts: ["flows.example.com"] }]);
    });

    it("tells Prometheus where the metrics are", async () => {
        await deploy({ ...ARGS, monitoring: { serviceMonitor: true, labels: { release: "prometheus" } } });
        const monitor = one("ServiceMonitor");
        expect(monitor.metadata.labels.release).toBe("prometheus");
        expect(monitor.spec.endpoints).toEqual([{ port: "management", path: "/q/metrics", interval: "30s" }]);
        expect(one("Service").metadata.labels).toMatchObject(monitor.spec.selector.matchLabels);
        expect(one("Service").spec.ports.map((port: any) => port.name)).toContain("management");
    });

    it("only lets in who the policy names", async () => {
        const from = [{ namespaceSelector: { matchLabels: { name: "ingress" } } }];
        await deploy({ ...ARGS, networkPolicy: { from } });
        /* Without monitoringFrom, no rule for the other port: an empty one would open it to everyone */
        expect(one("NetworkPolicy").spec.ingress).toEqual([{ from, ports: [{ port: "http" }] }]);
    });
});
