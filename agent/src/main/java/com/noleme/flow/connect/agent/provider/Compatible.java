package com.noleme.flow.connect.agent.provider;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.OpenAiModel;
import com.noleme.flow.connect.agent.model.OpenAiProperties;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.Secret;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * The models of a server whose API has the format of OpenAI.
 */
@JsonClassDescription("A model on any other server whose API has the format of OpenAI, such as Mistral, Ollama or vLLM")
public record Compatible(
    @JsonPropertyDescription("The id of the model, as the server names it. It has to be able to call tools if agents use some") String name,
    @JsonPropertyDescription("The address of the API, such as `http://localhost:11434/v1` for Ollama") URI base,
    @JsonPropertyDescription("The API key, if the server needs one") Optional<Secret> key,
    @JsonPropertyDescription("The time limit for each turn of the model") @JsonProperty(defaultValue = "PT10M") Duration timeout,
    @JsonPropertyDescription("How many times to ask before giving up, when the server is too busy") @JsonProperty(defaultValue = "3") @Limits(min = 1) int attempts
) implements Provider {
    @Override
    public AgentModel open(SecretResolver secrets)
    {
        var properties = OpenAiProperties.compatible(this.base).within(this.timeout, this.attempts);
        return new OpenAiModel(properties, this.key.map(key -> secrets.require(key.secret())), this.name);
    }
}
