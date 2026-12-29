import * as pulumi from "@pulumi/pulumi";
import * as k8s from "@pulumi/kubernetes";
import {PlaygroundArgs} from "./playground-args";
import {VolumeArgs} from "./volumes-args";

/** A folder of the app that a volume can hold. */
interface FolderSpec {
    name: string;
    path: string;
    volume?: VolumeArgs;
    readOnly: boolean;
}

/** What the pod mounts for them. */
export interface Folders {
    volumes: k8s.types.input.core.v1.Volume[];
    volumeMounts: k8s.types.input.core.v1.VolumeMount[];
}

/**
 * The folders that the app writes in, as the rest of its file system is read-only, and the one of the custom modules.
 */
export function createFolders(args: PlaygroundArgs, labels: {[key: string]: string}, opts: pulumi.CustomResourceOptions): Folders {
    const folders: FolderSpec[] = [
        /* SQLite and Kafka unpack native libraries there */
        { name: "tmp", path: "/tmp", readOnly: false },
        { name: "data", path: "/deployments/data", volume: args.data, readOnly: false },
        ...(args.customModules ? [{ name: "custom-modules", path: "/deployments/custom-modules", volume: args.customModules, readOnly: true }] : []),
    ];
    return {
        volumes: folders.map(folder => createVolume(folder, args, labels, opts)),
        volumeMounts: folders.map(folder => ({ name: folder.name, mountPath: folder.path, readOnly: folder.readOnly })),
    };
}

function createVolume(folder: FolderSpec, args: PlaygroundArgs, labels: {[key: string]: string}, opts: pulumi.CustomResourceOptions): k8s.types.input.core.v1.Volume {
    if (!folder.volume)
        return { name: folder.name, emptyDir: {} };
    if (!folder.volume.existingClaimName && !folder.volume.pvc)
        throw new Error(`The volume ${folder.name} requires existingClaimName or pvc`);

    const claimName = folder.volume.existingClaimName ?? createClaim(folder, args, labels, opts).metadata.name;
    return { name: folder.name, persistentVolumeClaim: { claimName: claimName, readOnly: folder.readOnly } };
}

function createClaim(folder: FolderSpec, args: PlaygroundArgs, labels: {[key: string]: string}, opts: pulumi.CustomResourceOptions): k8s.core.v1.PersistentVolumeClaim {
    const pvc = folder.volume!.pvc!;
    return new k8s.core.v1.PersistentVolumeClaim(`playground-service-${folder.name}-${args.environment}`, {
        metadata: {
            namespace: args.namespace,
            labels: labels,
            /* Some storage classes only bind a claim once a pod uses it: waiting for it before the pod would never end */
            annotations: { "pulumi.com/skipAwait": "true" },
        },
        spec: {
            accessModes: pvc.accessModes ?? ["ReadWriteOnce"],
            storageClassName: pvc.storageClassName,
            resources: { requests: { storage: pvc.size } },
        },
    }, opts);
}
