import * as pulumi from "@pulumi/pulumi";
import {AppConfig, AppConfigCompiler, AppPackage, PlaygroundArgs} from "./playground-args";

/** Fixed, not auto-named, for the app to know the names that it is reached by. */
export function serviceName(args: PlaygroundArgs): string {
    return `playground-service-${args.environment}`;
}

/**
 * Writes the host names that the app answers to, as it refuses the others, and has it trust what the ingress tells about HTTPS.
 */
export class NetworkConfigCompiler implements AppConfigCompiler {
    compile(config: AppConfig, args: PlaygroundArgs): AppPackage {
        if (args.config?.hosts !== undefined)
            throw new Error("config.hosts is written by the component: list the names in hosts instead");

        const service = serviceName(args);
        const names: pulumi.Input<string>[] = [
            /* The assistant asks the app itself */
            "localhost",
            "127.0.0.1",
            service,
            pulumi.interpolate`${service}.${args.namespace}`,
            pulumi.interpolate`${service}.${args.namespace}.svc`,
            pulumi.interpolate`${service}.${args.namespace}.svc.cluster.local`,
            ...(args.ingress ? [args.ingress.host] : []),
            ...(args.hosts ?? []),
        ];
        config.playground.hosts = pulumi.all(names).apply(all => all.join(","));

        if (args.ingress) {
            config.quarkus = config.quarkus ?? {};
            config.quarkus.http = { proxy: { "proxy-address-forwarding": true } };
        }
        return { config: config };
    }
}
