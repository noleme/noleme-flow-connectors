# The Playground on Kubernetes

[The playground](../14-playground.md) can run in a cluster, with a [Pulumi](https://www.pulumi.com) package in TypeScript: `@noleme/flow-playground-pulumi`.
It deploys the image `noleme/flow-playground`, with its configuration, its secrets, its database connection and its ingress.

## Getting Started

You need a cluster with an ingress controller, a namespace, a PostgreSQL database, and an identity provider for [the login](../playground/team.md#setting-up-the-login).

In a Pulumi project:

```
npm install @noleme/flow-playground-pulumi@0.11.0-rc.3 @pulumi/kubernetes @pulumi/pulumi
```

```typescript
import * as pulumi from "@pulumi/pulumi";
import { PersistenceMode, PlaygroundResource } from "@noleme/flow-playground-pulumi";

const config = new pulumi.Config();

export const playground = new PlaygroundResource("playground", {
    namespace: "flows",
    environment: "production",
    security: {
        enabled: true,
        oidc: {
            authServerUrl: "https://id.example.com/realms/team",
            clientId: "playground",
            credentials: { secret: config.requireSecret("clientSecret") },
        },
        roles: { admin: ["flow-admins"], viewer: ["*"] },
    },
    persistence: {
        type: PersistenceMode.POSTGRESQL,
        host: "db.example.com",
        databaseName: "playground",
        username: "playground",
        password: config.requireSecret("databasePassword"),
    },
    ingress: { host: "flows.example.com", className: "traefik", tlsSecretName: "flows-tls" },
});
```

```
pulumi config set --secret clientSecret
pulumi config set --secret databasePassword
pulumi up
```

At the identity provider, allow the client to redirect to `https://flows.example.com/auth/callback` and `https://flows.example.com/logout`.

[The README of the package](/playground/app/src/main/pulumi/README.md) lists all the arguments.

### One Configuration for Each Stack

If you deploy several playgrounds, such as a staging and a production one, keep the arguments in the configuration of each stack. The program is then the same for all:

```typescript
import * as pulumi from "@pulumi/pulumi";
import { PlaygroundArgs, PlaygroundResource } from "@noleme/flow-playground-pulumi";

const config = new pulumi.Config();

export const playground = new PlaygroundResource("playground", config.requireObject<PlaygroundArgs>("service"));
```

In `Pulumi.production.yaml`, where `flow-playground` is the name of your Pulumi project:

```yaml
config:
  flow-playground:service:
    namespace: flows
    environment: production
    security:
      enabled: true
      oidc:
        authServerUrl: https://id.example.com/realms/team
        clientId: playground
      roles:
        admin: [flow-admins]
        viewer: ["*"]
    persistence:
      type: POSTGRESQL
      host: db.example.com
      databaseName: playground
      username: playground
    ingress:
      host: flows.example.com
      className: traefik
      tlsSecretName: flows-tls
```

Then add the secrets, which Pulumi encrypts in the same file:

```
pulumi config set --secret --path 'service.security.oidc.credentials.secret'
pulumi config set --secret --path 'service.persistence.password'
```

## Good to Know Before You Start

* **There is only one pod, always.** Two playgrounds on one database would each take the runs of the other for lost ones. The package makes sure of it, even during an update. Don't scale it, and don't start a second one on the same database.
* **An update interrupts the flows that are running.** They are marked as lost, and you have to start them again. Runs that were waiting start after the update, and so do schedules. The page is unavailable for about half a minute.
* **Flows run in the pod**, with its access to the network. Only make someone an admin if you trust them with that. The pod has no Kubernetes token, so flows can't use the API of the cluster.
* **Protect the port 9190.** It has the health and the metrics, and no login. The ingress doesn't open it, but the rest of the cluster can reach it unless you set a [network policy](#who-can-reach-it).

## Database

| | PostgreSQL | SQLite |
|---|---|---|
| **For** | a team | trying it, or a small installation |
| **Where the data is** | in your own database: the package doesn't create one | in a file, on a volume of the pod |
| **Backup** | the one of your database | none: take snapshots of the volume |

Runs, results and metrics are in the database too. [`playground.history`](../playground/configuration.md) limits what is kept.

SQLite needs a disk. A network file system, such as NFS, can corrupt it. If you delete the playground, its volume stays: delete the claim `database-…` yourself if you don't need it any longer.

## Settings

`config` is what goes under `playground` in [`application.yaml`](../playground/configuration.md), with the same keys. For example, this adds a [connection for all workspaces](../playground/connections.md#provisioned-connections) and changes a limit:

```typescript
config: {
    connections: {
        warehouse: {
            type: "jdbc",
            config: { url: "jdbc:postgresql://warehouse.example.com/sales", user: "reader", password: { secret: "WAREHOUSE_PASSWORD" } },
        },
    },
    scheduler: { timeout: "2H" },
},
secrets: {
    provisioned: { WAREHOUSE_PASSWORD: config.requireSecret("warehousePassword") },
},
```

The login, the database and the host names have arguments of their own. A change in `config` restarts the playground.

### Secrets

* `secrets.provisioned` has secrets that Pulumi keeps, by name. Flows and connections use them as `{ secret: WAREHOUSE_PASSWORD }`.
* `secrets.existingSecrets` lists Kubernetes Secrets that another tool makes, such as the External Secrets Operator. Each of their keys is a secret.

When a provisioned secret changes, `pulumi up` restarts the playground, as for `config`. When an existing Secret changes, the playground has the new value within a minute or two, without a restart. A connection that is already open keeps the former one: restart the playground if it stops working.

### The Assistant

[The assistant](../playground/assistant.md) needs a model, from [the provider of your choice](../playground/assistant.md#choosing-the-model). Everything else works without one. For example, with OpenAI:

```typescript
config: {
    chat: {
        model: "openai",
        models: {
            openai: { provider: "OPENAI", name: "the-id-of-the-model", key: { secret: "OPENAI_API_KEY" } },
        },
    },
},
secrets: {
    provisioned: { OPENAI_API_KEY: config.requireSecret("openaiKey") },
},
```

For Mistral, Ollama or any server whose API has the format of OpenAI, use the provider `COMPATIBLE` and its address in `base`.
For Anthropic, only the secret `ANTHROPIC_API_KEY` is needed: its model is already described, and is the default.

### Files and Modules

* `data` gives a volume to the connection `folder`. Without it, its files are lost each time the pod is replaced.
* `customModules` is a volume with the JARs of [your own modules](../playground/modules.md#your-own-modules).

## Who Can Reach It

`networkPolicy` only lets in what you list, if the network of your cluster applies policies:

```typescript
networkPolicy: {
    from: [{ namespaceSelector: { matchLabels: { "kubernetes.io/metadata.name": "traefik" } } }],
    monitoringFrom: [{ namespaceSelector: { matchLabels: { "kubernetes.io/metadata.name": "monitoring" } } }],
},
```

Programs in the cluster can call [the flows that are APIs](../playground/schedules-and-apis.md#calling-a-flow-from-a-program) at `http://playground-service-production.flows`, with an API key. The playground refuses requests to a name that it doesn't know: add yours to `hosts`.

## Watching It

The port 9190 has `/q/health/ready`, `/q/health/live` and, for Prometheus, `/q/metrics`. With the Prometheus operator:

```typescript
monitoring: { serviceMonitor: true, labels: { release: "prometheus" } },
```

[Metrics of the Playground](../playground/metrics.md) lists the metrics, and has two dashboards to import in your Grafana. The package deploys neither Prometheus nor Grafana, and the ingress never leads to that port.

`kubectl -n flows logs -l app.kubernetes.io/name=flow-playground` shows the log.

## Updating

The package and the image are released together, with the same version. Update the package, then run `pulumi up`:

```
npm install @noleme/flow-playground-pulumi@0.11.0-rc.3
```

The new version updates the database when it starts, and an older version may not be able to read it afterwards. Back up the database first.

`container.imageVersion` chooses another version of the image, and `container.imageOverride` another registry.

## When Something Goes Wrong

* **Every page answers `400`**: the playground doesn't know the name that you use. Add it to `hosts`.
* **The sign-in comes back to `http://`**: the ingress has to send the header `X-Forwarded-Proto`. Most do.
* **The pod doesn't start**: look at its log. A database that can't be reached and a mistake in `config` are the usual reasons.
* **The assistant or a long call is cut off**: raise the time limit of the ingress. An answer of the assistant can take 5 minutes, and a call 30 seconds.
