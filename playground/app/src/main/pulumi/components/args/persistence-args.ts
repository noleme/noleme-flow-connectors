import * as pulumi from "@pulumi/pulumi";

export enum PersistenceMode {
    POSTGRESQL = "POSTGRESQL",
    SQLITE = "SQLITE",
}

interface PersistenceProfileBase {
    type: PersistenceMode;
}

/** An existing PostgreSQL database, only for this playground. The recommended mode. */
export interface PostgreSql extends PersistenceProfileBase {
    type: PersistenceMode.POSTGRESQL;
    /** With its port if it isn't 5432, such as `db.example.com:5433`. */
    host: pulumi.Input<string>;
    databaseName: pulumi.Input<string>;
    username: pulumi.Input<string>;
    /** As a Pulumi secret: it is written to the `application.yaml` override, itself a Secret. */
    password: pulumi.Input<string>;
    /** Parameters of the JDBC URL, such as `{ sslmode: "require" }`. */
    parameters?: { [name: string]: string };
}

/** A file, on a volume of the pod. Nothing backs it up: take snapshots of the volume. */
export interface Sqlite extends PersistenceProfileBase {
    type: PersistenceMode.SQLITE;
    /** `10Gi` by default. */
    size?: pulumi.Input<string>;
    /** The default one of the cluster otherwise. SQLite needs a disk: a network file system such as NFS can corrupt it. */
    storageClassName?: pulumi.Input<string>;
}

export type PersistenceProfile = PostgreSql | Sqlite;
