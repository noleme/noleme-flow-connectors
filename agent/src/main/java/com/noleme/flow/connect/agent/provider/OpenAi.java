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
 * The models of OpenAI.
 */
@JsonClassDescription("A model of OpenAI")
public record OpenAi(
    @JsonPropertyDescription("The id of the model, as OpenAI names it") String name,
    @JsonPropertyDescription("The API key. Requests are billed to its owner") Secret key,
    @JsonPropertyDescription("The address of a proxy, to use in place of that of OpenAI") Optional<URI> base,
    @JsonPropertyDescription("The time limit for each turn of the model") @JsonProperty(defaultValue = "PT10M") Duration timeout,
    @JsonPropertyDescription("How many times to ask before giving up, when the API is too busy") @JsonProperty(defaultValue = "3") @Limits(min = 1) int attempts
) implements Provider {
    @Override
    public AgentModel open(SecretResolver secrets)
    {
        var properties = this.base.map(OpenAiProperties.DEFAULT::at).orElse(OpenAiProperties.DEFAULT).within(this.timeout, this.attempts);
        return new OpenAiModel(properties, Optional.of(secrets.require(this.key.secret())), this.name);
    }
}
