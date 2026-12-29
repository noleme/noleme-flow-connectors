import {AppConfig, AppConfigCompiler, AppPackage, PlaygroundArgs} from "./playground-args";

/**
 * The image names the model of the assistant in a variable, which wins over `application.yaml`: a choice made in `config` goes there too.
 */
export class ChatConfigCompiler implements AppConfigCompiler {
    compile(config: AppConfig, args: PlaygroundArgs): AppPackage {
        const model = args.config?.chat?.model;
        return {
            config: config,
            envVariables: model === undefined ? [] : [{ name: "PLAYGROUND_CHAT_MODEL", value: model }],
        };
    }
}
