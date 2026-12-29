import * as pulumi from "@pulumi/pulumi";

/** Either an existing claim, or one that the component makes. */
export interface VolumeArgs {
    existingClaimName?: pulumi.Input<string>;
    pvc?: {
        size: pulumi.Input<string>;
        storageClassName?: pulumi.Input<string>;
        /** `["ReadWriteOnce"]` by default. */
        accessModes?: pulumi.Input<pulumi.Input<string>[]>;
    };
}
