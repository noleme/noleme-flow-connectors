import * as pulumi from "@pulumi/pulumi";
import {AppConfig, AppConfigCompiler, AppPackage, PlaygroundArgs} from "./playground-args";

/**
 * Writes the login to `playground.login`.
 */
export class SecurityConfigCompiler implements AppConfigCompiler {
    compile(config: AppConfig, args: PlaygroundArgs): AppPackage {
        if (args.config?.login !== undefined)
            throw new Error("config.login is written by the component: use security instead");

        const security = args.security;
        if (!security)
            throw new Error("security is required. To run without a login, set security.enabled to false");
        if (!security.enabled) {
            pulumi.log.warn("security.enabled is false: anyone who reaches the playground is an admin, and their flows can use whatever the pod can reach");
            config.playground.login = { enabled: false };
            return { config: config };
        }

        const oidc = security.oidc;
        if (!oidc)
            throw new Error("security.oidc is required when security.enabled is true");
        if (oidc.credentials?.secret === undefined)
            throw new Error("security.oidc.credentials.secret is required when security.enabled is true");
        if (!security.roles?.admin?.length)
            throw new Error("security.roles.admin is required when security.enabled is true, or nobody can administer the playground");

        config.playground.login = {
            enabled: true,
            server: oidc.authServerUrl,
            client: oidc.clientId,
            secret: oidc.credentials.secret,
            roles: Object.fromEntries(
                Object.entries(security.roles).map(([role, who]) => [role, pulumi.all(who as pulumi.Input<string>[]).apply(all => all.join(","))])
            ),
            ...(security.apiKeys?.maxValidity !== undefined && { keys: { "max-validity": security.apiKeys.maxValidity } }),
        };
        return { config: config };
    }
}
