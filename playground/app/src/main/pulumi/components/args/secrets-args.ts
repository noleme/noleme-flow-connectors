import * as pulumi from "@pulumi/pulumi";

/**
 * What flows and connections name with `{ secret: KEY }`, and the API key of the assistant's model, such as `OPENAI_API_KEY` or `ANTHROPIC_API_KEY`.
 */
export interface SecretsConfig {
    /** Secrets set with the deployment, by key, each value a Pulumi secret. A key is made of letters, digits, `_`, `-` and `.`. */
    provisioned?: {
        [key: string]: pulumi.Input<string>;
    };
    /** Kubernetes Secrets of the namespace, created outside the stack. Each of their keys is a secret, next to the provisioned ones. */
    existingSecrets?: pulumi.Input<string>[];
}
