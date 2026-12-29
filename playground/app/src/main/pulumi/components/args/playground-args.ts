import * as pulumi from "@pulumi/pulumi";
import * as k8s from "@pulumi/kubernetes";
import {JVMOptions} from "../utils/tools";
import {IngressArgs, MonitoringArgs, NetworkPolicyArgs} from "./k8s-args";
import {PersistenceProfile} from "./persistence-args";
import {SecretsConfig} from "./secrets-args";
import {SecurityConfig} from "./security-args";
import {VolumeArgs} from "./volumes-args";

/**
 * What goes under `playground` in the app's `application.yaml`, with the same keys: connections, workspaces, limits, chat models. See
 * https://github.com/noleme/noleme-flow-connectors/blob/master/doc/playground/configuration.md
 *
 * Keys are written as they are, since some of them are names: `max-runs`, not `maxRuns`.
 */
export interface PlaygroundConfig {
    [key: string]: any;
}

/** The content of the app's `application.yaml`. */
export interface AppConfig {
    playground: PlaygroundConfig;
    quarkus?: { [key: string]: any; };
}

export interface AppConfigCompiler {
    compile(config: AppConfig, args: PlaygroundArgs): AppPackage;
}

export interface AppPackage {
    config: AppConfig;
    envVariables?: k8s.types.input.core.v1.EnvVar[];
}

export interface PlaygroundArgs {
    /** An existing namespace. */
    namespace: pulumi.Input<string>;
    /** Ends the names of the resources, such as `production`. */
    environment: string;
    config?: PlaygroundConfig;
    /** Who can use the playground. Required, as without a login anyone who reaches it is an admin. */
    security: SecurityConfig;
    persistence: PersistenceProfile;
    secrets?: SecretsConfig;
    /** The files of the connection `folder`. Without it, they are lost each time the pod is replaced. */
    data?: VolumeArgs;
    /** The JARs of your own modules. */
    customModules?: VolumeArgs;
    container?: {
        /** The version of this package by default: both are released together. */
        imageVersion?: pulumi.Input<string>;
        /** `noleme/flow-playground` by default. */
        imageOverride?: pulumi.Input<string>;
        /** Existing Secrets of the namespace, for an image in a private registry. */
        pullSecrets?: pulumi.Input<string>[];
    };
    ingress?: IngressArgs;
    /** Other names that the playground is reached by. Those of the ingress and of the Service are already allowed. */
    hosts?: pulumi.Input<string>[];
    monitoring?: MonitoringArgs;
    /** Who can reach the pod. Without it, the whole cluster can, unless the namespace has policies of its own. */
    networkPolicy?: NetworkPolicyArgs;
    /** An existing ServiceAccount for the pod. Its token isn't mounted: flows could use it. */
    serviceAccountName?: pulumi.Input<string>;
    /** Additional containers of the pod. */
    sidecars?: k8s.types.input.core.v1.Container[];
    /** 500m and 1Gi requested, and at most 2Gi, by default. */
    resources?: k8s.types.input.core.v1.ResourceRequirements;
    jvmOptions?: JVMOptions;
}
