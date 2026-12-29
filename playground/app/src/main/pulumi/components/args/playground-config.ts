import {ChatConfigCompiler} from "./chat-config";
import {WorkloadConfig, WorkloadType} from "./k8s-config";
import {NetworkConfigCompiler} from "./network-config";
import {PersistenceMode} from "./persistence-args";
import {PersistenceConfigCompiler} from "./persistence-config";
import {AppConfig, AppConfigCompiler, AppPackage, PlaygroundArgs} from "./playground-args";
import {SecurityConfigCompiler} from "./security-config";

export function compileNativeConfig(args: PlaygroundArgs): Required<AppPackage> {
    const compilers: AppConfigCompiler[] = [
        new PersistenceConfigCompiler(),
        new SecurityConfigCompiler(),
        new NetworkConfigCompiler(),
        new ChatConfigCompiler(),
    ];

    /* Each one adds its part. The arguments themselves stay as they were given */
    const compiled: Required<AppPackage> = { config: { playground: { ...args.config } } as AppConfig, envVariables: [] };
    for (const compiler of compilers) {
        const pass = compiler.compile(compiled.config, args);
        compiled.config = pass.config;
        compiled.envVariables.push(...(pass.envVariables ?? []));
    }

    return compiled;
}

export function compileWorkloadConfig(args: PlaygroundArgs): WorkloadConfig {
    switch (args.persistence.type) {
        case PersistenceMode.POSTGRESQL:
            return { workloadType: WorkloadType.DEPLOYMENT };
        case PersistenceMode.SQLITE:
            return { workloadType: WorkloadType.STATEFUL_SET };
    }
}
