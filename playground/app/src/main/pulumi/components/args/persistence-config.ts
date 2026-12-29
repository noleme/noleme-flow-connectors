import * as pulumi from "@pulumi/pulumi";
import * as k8s from "@pulumi/kubernetes";
import {PersistenceMode, Sqlite} from "./persistence-args";
import {AppConfig, AppConfigCompiler, AppPackage, PlaygroundArgs} from "./playground-args";

/* Where the image has the app write its SQLite file */
const DATABASE_PATH = "/deployments/db";
const DATABASE_VOLUME_NAME = "database";

/**
 * Tells the app which database it has.
 */
export class PersistenceConfigCompiler implements AppConfigCompiler {
    compile(config: AppConfig, args: PlaygroundArgs): AppPackage {
        const persistence = args.persistence;
        switch (persistence.type) {
            case PersistenceMode.SQLITE:
                config.playground.database = "sqlite";
                return { config: config };

            case PersistenceMode.POSTGRESQL: {
                const parameters = new URLSearchParams(persistence.parameters).toString();
                config.playground.database = "postgresql";
                config.quarkus = config.quarkus ?? {};
                config.quarkus.datasource = {
                    postgresql: {
                        username: persistence.username,
                        password: persistence.password,
                        jdbc: { url: pulumi.interpolate`jdbc:postgresql://${persistence.host}/${persistence.databaseName}${parameters ? `?${parameters}` : ""}` },
                    },
                };
                return { config: config };
            }
        }

        throw new Error(`Unsupported persistence type: ${(persistence as { type: string }).type}`);
    }
}

export function createDatabaseVolumeMount(): k8s.types.input.core.v1.VolumeMount {
    return { name: DATABASE_VOLUME_NAME, mountPath: DATABASE_PATH };
}

/** The volume of the StatefulSet, which stays if the StatefulSet is deleted. */
export function createDatabaseVolumeClaim(persistence: Sqlite): k8s.types.input.core.v1.PersistentVolumeClaim {
    return {
        metadata: { name: DATABASE_VOLUME_NAME },
        spec: {
            accessModes: ["ReadWriteOnce"],
            storageClassName: persistence.storageClassName,
            resources: { requests: { storage: persistence.size ?? "10Gi" } },
        },
    };
}
