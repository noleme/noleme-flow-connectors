package com.noleme.flow.connect.agent.provider;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.ClaudeCodeModel;
import com.noleme.flow.connect.agent.model.ClaudeCodeProperties;
import com.noleme.flow.connect.module.secret.SecretResolver;

import java.time.Duration;
import java.util.Optional;

/**
 * Claude Code, on this machine. The command isn't a setting: whoever writes a flow would choose what this machine runs.
 */
@JsonClassDescription("The `claude` command of the server that runs the flow, with its login. It starts once for each value: it's made for tens of them, not thousands")
public record ClaudeCode(
    @JsonPropertyDescription("The model, such as `opus` or `claude-opus-5-6`. If empty, the one that the command uses by default") Optional<String> name,
    @JsonPropertyDescription("Lets agents search the web and read its pages") @JsonProperty(defaultValue = "false") boolean web,
    @JsonPropertyDescription("The time limit for the whole answer to a value") @JsonProperty(defaultValue = "PT10M") Duration timeout
) implements Provider
{
    @Override
    public AgentModel open(SecretResolver secrets)
    {
        var model = new ClaudeCodeModel(ClaudeCodeProperties.DEFAULT.within(this.timeout), this.name);
        return this.web ? model.withWeb() : model;
    }
}
