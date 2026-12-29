import * as pulumi from "@pulumi/pulumi";
import * as k8s from "@pulumi/kubernetes";

export interface IngressArgs {
    host: pulumi.Input<string>;
    className?: pulumi.Input<string>;
    annotations?: { [key: string]: pulumi.Input<string> };
    /** An existing TLS Secret, or the one that cert-manager makes. People can't sign in over plain HTTP. */
    tlsSecretName?: pulumi.Input<string>;
}

export interface MonitoringArgs {
    /** Has the Prometheus operator read `/q/metrics`. The cluster needs its `ServiceMonitor` type. */
    serviceMonitor: boolean;
    /** What your Prometheus selects monitors by, such as `{ release: "prometheus" }`. */
    labels?: { [key: string]: pulumi.Input<string> };
    /** `30s` by default. */
    interval?: pulumi.Input<string>;
}

export interface NetworkPolicyArgs {
    /** Who can reach the page and the API, such as the namespace of the ingress controller. */
    from: k8s.types.input.networking.v1.NetworkPolicyPeer[];
    /** Who can reach the health and the metrics, such as the namespace of Prometheus. */
    monitoringFrom?: k8s.types.input.networking.v1.NetworkPolicyPeer[];
}
