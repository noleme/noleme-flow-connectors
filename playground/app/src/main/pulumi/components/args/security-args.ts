import * as pulumi from "@pulumi/pulumi";

/**
 * The login, written to `playground.login`. See
 * https://github.com/noleme/noleme-flow-connectors/blob/master/doc/playground/team.md
 */
export interface SecurityConfig {
    /** With `false`, anyone who reaches the playground is an admin: their flows can use whatever the pod can reach. */
    enabled: boolean;
    oidc?: OidcConfig;
    roles?: RolesConfig;
    apiKeys?: {
        /** How long an API key can work, at most: `365D` by default. */
        maxValidity?: pulumi.Input<string>;
    };
}

/** The identity provider. */
export interface OidcConfig {
    /** The issuer URL. */
    authServerUrl: pulumi.Input<string>;
    clientId: pulumi.Input<string>;
    credentials: {
        /** The client secret, as a Pulumi secret: it is written to the `application.yaml` override, itself a Secret. */
        secret: pulumi.Input<string>;
    };
}

/** Roles or groups of the provider, emails that it verified, or `"*"` for everyone who signs in. */
export interface RolesConfig {
    /** Required: nobody could give a role to the others otherwise. */
    admin: pulumi.Input<string>[];
    operator?: pulumi.Input<string>[];
    viewer?: pulumi.Input<string>[];
    caller?: pulumi.Input<string>[];
}
