import * as k8s from "@pulumi/kubernetes";
import {ConfGroup} from "../utils/tools";
import {PlaygroundArgs} from "./playground-args";

/* The app finds no other key */
const SECRET_KEY_PATTERN = /^[A-Za-z0-9_.-]+$/;
const SECRETS_PATH = "/deployments/secrets";
const SECRETS_VOLUME_NAME = "secrets";

/**
 * The provisioned secrets, one file per key, or `undefined` when there are none.
 * Throws if the app couldn't find a key.
 */
export function createProvisionedSecretsConf(args: PlaygroundArgs): ConfGroup | undefined {
    const provisioned = args.secrets?.provisioned ?? {};
    const keys = Object.keys(provisioned);
    if (keys.length === 0)
        return undefined;

    const invalid = keys.filter(key => !SECRET_KEY_PATTERN.test(key));
    if (invalid.length > 0)
        throw new Error(`Unsupported secrets.provisioned keys: ${invalid.join(", ")}. A key is made of letters, digits, "_", "-" and "."`);

    return new ConfGroup(SECRETS_PATH, SECRETS_VOLUME_NAME, keys.map(key => ({ filename: key, data: provisioned[key] })));
}

/** One directory for all the secrets, as the app reads a single one. `undefined` when there are none. */
export function createSecretsVolume(args: PlaygroundArgs, provisioned?: k8s.core.v1.Secret): k8s.types.input.core.v1.Volume | undefined {
    const names = [...(provisioned ? [provisioned.metadata.name] : []), ...(args.secrets?.existingSecrets ?? [])];
    return names.length === 0 ? undefined : {
        name: SECRETS_VOLUME_NAME,
        projected: { sources: names.map(name => ({ secret: { name: name } })) },
    };
}

export function createSecretsVolumeMount(): k8s.types.input.core.v1.VolumeMount {
    return { name: SECRETS_VOLUME_NAME, mountPath: SECRETS_PATH, readOnly: true };
}
