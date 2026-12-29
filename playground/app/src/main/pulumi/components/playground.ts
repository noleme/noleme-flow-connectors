import * as pulumi from "@pulumi/pulumi";
import * as k8s from "@pulumi/kubernetes";
import {version} from "../package.json";
import {createOverrideConf} from "./args/commons-config";
import {WorkloadType} from "./args/k8s-config";
import {serviceName} from "./args/network-config";
import {createDatabaseVolumeClaim, createDatabaseVolumeMount} from "./args/persistence-config";
import {Sqlite} from "./args/persistence-args";
import {PlaygroundArgs} from "./args/playground-args";
import {compileNativeConfig, compileWorkloadConfig} from "./args/playground-config";
import {createProvisionedSecretsConf, createSecretsVolume, createSecretsVolumeMount} from "./args/secrets-config";
import {createFolders} from "./args/volumes-config";
import {createJVMString} from "./utils/tools";

/* The user of the image */
const USER = 185;
const HTTP_PORT = 8190;
/* The health and the metrics, which have no login */
const MANAGEMENT_PORT = 9190;

/**
 * A playground: a single pod, with its configuration, its Service and, if asked for, its Ingress and its monitoring.
 */
export class PlaygroundResource extends pulumi.ComponentResource {
    public readonly service: k8s.core.v1.Service;
    public readonly workload: k8s.apps.v1.Deployment | k8s.apps.v1.StatefulSet;

    constructor(name: string, args: PlaygroundArgs, opts?: pulumi.ComponentResourceOptions) {
        super("noleme:flow:Playground", name, {}, opts);

        const selectorLabels: {[key: string]: string} = {
            "app.kubernetes.io/name": "flow-playground",
            "app.kubernetes.io/instance": `${name}-${args.environment}`,
        };
        const labels: {[key: string]: string} = {
            ...selectorLabels,
            "app.kubernetes.io/managed-by": "Pulumi",
        };

        this.service = new k8s.core.v1.Service(`playground-service-${args.environment}`, {
            metadata: {
                name: serviceName(args),
                namespace: args.namespace,
                labels: labels,
                /* It has no pod yet, and the StatefulSet needs its name */
                annotations: { "pulumi.com/skipAwait": "true" },
            },
            spec: {
                type: "ClusterIP",
                ports: [
                    { name: "http", port: 80, targetPort: "http" },
                    { name: "management", port: MANAGEMENT_PORT, targetPort: "management" },
                ],
                selector: selectorLabels,
            },
        }, { parent: this });

        this.workload = this.createWorkload(args, selectorLabels, labels);

        if (args.ingress)
            this.createIngress(args, labels);
        if (args.monitoring?.serviceMonitor)
            this.createServiceMonitor(args, selectorLabels, labels);
        if (args.networkPolicy)
            this.createNetworkPolicy(args, selectorLabels, labels);

        this.registerOutputs({ service: this.service, workload: this.workload });
    }

    private createWorkload(
        args: PlaygroundArgs,
        selectorLabels: {[key: string]: string},
        labels: {[key: string]: string}
    ): k8s.apps.v1.Deployment | k8s.apps.v1.StatefulSet {
        const appPackage = compileNativeConfig(args);
        const confOverride = createOverrideConf(appPackage.config);
        const confOverrideSecret = new k8s.core.v1.Secret(`playground-service-config-${args.environment}`, confOverride.asSecretArgs(args.namespace, labels), { parent: this });

        const provisionedSecretsConf = createProvisionedSecretsConf(args);
        const provisionedSecretsSecret = provisionedSecretsConf
            ? new k8s.core.v1.Secret(`playground-service-secrets-${args.environment}`, provisionedSecretsConf.asSecretArgs(args.namespace, labels), { parent: this })
            : undefined;
        const secretsVolume = createSecretsVolume(args, provisionedSecretsSecret);
        const folders = createFolders(args, labels, { parent: this });
        const isStateful = compileWorkloadConfig(args).workloadType === WorkloadType.STATEFUL_SET;

        const container: k8s.types.input.core.v1.Container = {
            name: "playground",
            image: pulumi.interpolate`${args.container?.imageOverride ?? "noleme/flow-playground"}:${args.container?.imageVersion ?? version}`,
            ports: [
                { containerPort: HTTP_PORT, name: "http" },
                { containerPort: MANAGEMENT_PORT, name: "management" },
            ],
            resources: args.resources ?? {
                requests: { cpu: "500m", memory: "1Gi" },
                limits: { memory: "2Gi" },
            },
            env: [
                { name: "JAVA_OPTS", value: createJVMString(args.jvmOptions) },
                ...appPackage.envVariables,
            ],
            volumeMounts: [
                { name: confOverride.volumeName, mountPath: confOverride.path, readOnly: true },
                ...(secretsVolume ? [createSecretsVolumeMount()] : []),
                ...folders.volumeMounts,
                ...(isStateful ? [createDatabaseVolumeMount()] : []),
            ],
            securityContext: {
                allowPrivilegeEscalation: false,
                readOnlyRootFilesystem: true,
                capabilities: { drop: ["ALL"] },
            },
            /* Two minutes, for a new version to update a large database */
            startupProbe: {
                httpGet: { port: "management", path: "/q/health/started" },
                periodSeconds: 2,
                failureThreshold: 60,
            },
            readinessProbe: {
                httpGet: { port: "management", path: "/q/health/ready" },
                timeoutSeconds: 5,
            },
            /* A restart loses the runs in progress: only when nothing answers for a minute */
            livenessProbe: {
                httpGet: { port: "management", path: "/q/health/live" },
                timeoutSeconds: 5,
                failureThreshold: 6,
            },
        };

        const podTemplateSpec: k8s.types.input.core.v1.PodTemplateSpec = {
            metadata: {
                labels: labels,
                annotations: {
                    /* The app reads its configuration when it starts */
                    "flow.noleme.com/config-resource-version": confOverrideSecret.metadata.resourceVersion,
                },
            },
            spec: {
                imagePullSecrets: args.container?.pullSecrets?.map(secret => ({ name: secret })),
                serviceAccountName: args.serviceAccountName,
                automountServiceAccountToken: false,
                /* The app stops its runs in a few seconds */
                terminationGracePeriodSeconds: 30,
                securityContext: {
                    runAsNonRoot: true,
                    runAsUser: USER,
                    runAsGroup: 0,
                    fsGroup: USER,
                    fsGroupChangePolicy: "OnRootMismatch",
                    seccompProfile: { type: "RuntimeDefault" },
                },
                containers: [container, ...(args.sidecars ?? [])],
                volumes: [
                    { name: confOverride.volumeName, secret: { secretName: confOverrideSecret.metadata.name } },
                    ...(secretsVolume ? [secretsVolume] : []),
                    ...folders.volumes,
                ],
            },
        };

        const workloadName = `playground-service-${args.environment}`;
        const workloadMetadata: k8s.types.input.meta.v1.ObjectMeta = { namespace: args.namespace, labels: labels };

        /* Never two pods, not even during an update: each takes the runs of the other for lost ones */
        if (isStateful)
            return new k8s.apps.v1.StatefulSet(workloadName, {
                metadata: workloadMetadata,
                spec: {
                    serviceName: this.service.metadata.name,
                    selector: { matchLabels: selectorLabels },
                    replicas: 1,
                    template: podTemplateSpec,
                    volumeClaimTemplates: [createDatabaseVolumeClaim(args.persistence as Sqlite)],
                },
            }, { parent: this });
        return new k8s.apps.v1.Deployment(workloadName, {
            metadata: workloadMetadata,
            spec: {
                selector: { matchLabels: selectorLabels },
                replicas: 1,
                strategy: { type: "Recreate" },
                template: podTemplateSpec,
            },
        /* Another Deployment in place of this one would run next to it */
        }, { parent: this, deleteBeforeReplace: true });
    }

    private createIngress(args: PlaygroundArgs, labels: {[key: string]: string}): void {
        const ingress = args.ingress!;
        new k8s.networking.v1.Ingress(`playground-service-${args.environment}`, {
            metadata: { namespace: args.namespace, labels: labels, annotations: ingress.annotations },
            spec: {
                ingressClassName: ingress.className,
                rules: [{
                    host: ingress.host,
                    http: {
                        paths: [{
                            path: "/",
                            pathType: "Prefix",
                            backend: { service: { name: this.service.metadata.name, port: { name: "http" } } },
                        }],
                    },
                }],
                tls: ingress.tlsSecretName ? [{ secretName: ingress.tlsSecretName, hosts: [ingress.host] }] : [],
            },
        }, { parent: this });
    }

    private createServiceMonitor(args: PlaygroundArgs, selectorLabels: {[key: string]: string}, labels: {[key: string]: string}): void {
        new k8s.apiextensions.CustomResource(`playground-service-${args.environment}`, {
            apiVersion: "monitoring.coreos.com/v1",
            kind: "ServiceMonitor",
            metadata: { namespace: args.namespace, labels: { ...labels, ...args.monitoring!.labels } },
            spec: {
                selector: { matchLabels: selectorLabels },
                endpoints: [{ port: "management", path: "/q/metrics", interval: args.monitoring!.interval ?? "30s" }],
            },
        }, { parent: this });
    }

    private createNetworkPolicy(args: PlaygroundArgs, selectorLabels: {[key: string]: string}, labels: {[key: string]: string}): void {
        const {from, monitoringFrom} = args.networkPolicy!;
        /* An empty list would let everyone in. The probes come from the node, which policies let through */
        const rules = [{ port: "http", peers: from }, { port: "management", peers: monitoringFrom ?? [] }].filter(rule => rule.peers.length > 0);
        new k8s.networking.v1.NetworkPolicy(`playground-service-${args.environment}`, {
            metadata: { namespace: args.namespace, labels: labels },
            spec: {
                podSelector: { matchLabels: selectorLabels },
                policyTypes: ["Ingress"],
                ingress: rules.map(rule => ({ from: rule.peers, ports: [{ port: rule.port }] })),
            },
        }, { parent: this });
    }
}
