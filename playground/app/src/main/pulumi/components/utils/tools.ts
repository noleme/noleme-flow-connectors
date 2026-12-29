import * as pulumi from "@pulumi/pulumi";
import * as k8s from "@pulumi/kubernetes";

export interface JVMOptions {
    /** Three quarters of the memory limit by default. */
    xmx?: string;
    xms?: string;
}

export interface Conf {
    filename: string;
    data: pulumi.Input<string>;
}

/** Files that the app finds in a folder. */
export class ConfGroup {
    constructor(
        readonly path: string,
        readonly volumeName: string,
        readonly confs: Conf[]
    ) {}

    asSecretArgs(namespace: pulumi.Input<string>, labels: {[key: string]: string}): k8s.core.v1.SecretArgs {
        return {
            metadata: { namespace: namespace, labels: labels },
            stringData: pulumi.secret(Object.fromEntries(this.confs.map(conf => [conf.filename, conf.data]))),
        };
    }
}

export function createJVMString(options: JVMOptions = {}): string {
    return [
        ...(options.xms ? [`-Xms${options.xms}`] : []),
        /* Java only takes a quarter of the limit otherwise */
        options.xmx ? `-Xmx${options.xmx}` : "-XX:MaxRAMPercentage=75",
    ].join(" ");
}
