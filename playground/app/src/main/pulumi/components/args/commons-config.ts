import * as pulumi from "@pulumi/pulumi";
import * as yaml from "yaml";
import {ConfGroup} from "../utils/tools";
import {AppConfig} from "./playground-args";

/** The app reads `config/application.yaml` next to where it starts. */
export function createOverrideConf(config: AppConfig): ConfGroup {
    return new ConfGroup(
        "/deployments/config",
        "application-conf",
        [{
            filename: "application.yaml",
            data: pulumi.secret(pulumi.output(config).apply(it => yaml.stringify(it))),
        }]
    );
}
