# @noleme/flow-playground-pulumi

A Pulumi component resource that deploys the [Noleme Flow playground](https://github.com/noleme/noleme-flow-connectors/blob/master/doc/14-playground.md) to Kubernetes.

## Installation

```bash
npm install @noleme/flow-playground-pulumi @pulumi/kubernetes @pulumi/pulumi
```

## Basic Usage

```typescript
import * as pulumi from "@pulumi/pulumi";
import { PlaygroundArgs, PlaygroundResource } from "@noleme/flow-playground-pulumi";

const config = new pulumi.Config();

export const playground = new PlaygroundResource("playground", config.requireObject<PlaygroundArgs>("service"));
```

**[The guide](https://github.com/noleme/noleme-flow-connectors/blob/master/doc/kubernetes/README.md) has a sample of this configuration**, and explains how to choose the settings, what an update interrupts, and what to back up.

## Configuration Reference (`PlaygroundArgs`)

Give passwords and keys as Pulumi secrets, for example with `pulumi config set --secret --path 'service.persistence.password' <password>`.

### Required

* `namespace`: an existing namespace.
* `environment`: ends the names of the resources, such as `production`.
* `security`: the login.
  * `enabled`: with `false`, anyone who reaches the playground is an admin.
  * `oidc`: `authServerUrl`, `clientId` and `credentials.secret`.
  * `roles`: who is `admin` (required), `operator`, `viewer` or `caller`. Each is a list of roles or groups of the provider, verified emails, or `"*"`.
  * `apiKeys.maxValidity`: how long an API key can work, at most. `365D` by default.
* `persistence`: the database.
  * `type: POSTGRESQL`, with `host`, `databaseName`, `username`, `password`, and optional `parameters` of the JDBC URL.
  * `type: SQLITE`, with an optional `size` (`10Gi` by default) and `storageClassName`.

### Optional

* `config`: what goes under `playground` in the app's `application.yaml`, [with the same keys](https://github.com/noleme/noleme-flow-connectors/blob/master/doc/playground/configuration.md). `config.login` and `config.hosts` are refused: use `security` and `hosts`.
* `secrets.provisioned`: secrets by name, for connections, flows, and the model of the assistant.
* `secrets.existingSecrets`: names of Kubernetes Secrets whose keys are secrets too.
* `data`, `customModules`: a volume for the files of flows, and one for the JARs of your own modules. Each has either `existingClaimName`, or `pvc` with `size`, `storageClassName` and `accessModes`.
* `ingress`: `host`, `className`, `annotations`, `tlsSecretName`.
* `hosts`: other names that the playground is reached by.
* `monitoring`: `serviceMonitor`, `labels`, `interval`, for the Prometheus operator.
* `networkPolicy`: `from` and `monitoringFrom`, who can reach the page and the metrics.
* `container`: `imageVersion` (the version of this package by default), `imageOverride`, `pullSecrets`.
* `resources`: 500m and 1Gi requested, and at most 2Gi, by default.
* `jvmOptions`: `xmx` (three quarters of the memory limit by default) and `xms`.
* `serviceAccountName`, `sidecars`.

For anything else, such as tolerations, use a [transform](https://www.pulumi.com/docs/iac/concepts/resources/options/transforms/) of Pulumi.

### Outputs

* `service`: the Kubernetes Service. Its port `http` has the page and the API, and its port `management` has the health and the metrics.
* `workload`: the Deployment (PostgreSQL) or the StatefulSet (SQLite). It always has a single pod: don't scale it.

## Developing

```bash
npm ci
npm run check && npm test
```
