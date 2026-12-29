package com.noleme.flow.connect.agent.provider;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.agent.model.AgentModel;
import com.noleme.flow.connect.agent.model.AnthropicModel;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Limits;
import com.noleme.flow.connect.module.settings.Secret;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The Claude models, at Anthropic.
 */
@JsonClassDescription("A Claude model, at Anthropic")
public record Anthropic(
    @JsonPropertyDescription("The id of the model, such as `claude-opus-5-6`") String name,
    @JsonPropertyDescription("The API key. Requests are billed to its owner") Secret key,
    @JsonPropertyDescription("Lets agents search the web and read its pages. Anthropic bills the searches") @JsonProperty(defaultValue = "false") boolean web,
    @JsonPropertyDescription("Limits the web to these sites and their subdomains, such as `wikipedia.org`") Optional<List<String>> sites,
    @JsonPropertyDescription("The address of a proxy, to use in place of that of Anthropic") Optional<URI> base,
    @JsonPropertyDescription("The time limit for each turn of the model") @JsonProperty(defaultValue = "PT10M") Duration timeout,
    @JsonPropertyDescription("How many times to ask before giving up, when the API is too busy") @JsonProperty(defaultValue = "3") @Limits(min = 1) int attempts
) implements Provider
{
    public Anthropic
    {
        sites = sites.map(List::copyOf).filter(all -> !all.isEmpty());
        if (sites.isPresent() && !web)
            throw new IllegalArgumentException("sites are only used with web");
        if (base.isPresent() && !List.of("http", "https").contains(String.valueOf(base.get().getScheme())))
            throw new IllegalArgumentException("base starts with http:// or https://");
        if (!timeout.isPositive() || attempts < 1)
            throw new IllegalArgumentException("timeout has to be more than nothing, and attempts is 1 or more");
    }

    @Override
    public AgentModel open(SecretResolver secrets)
    {
        var client = AnthropicOkHttpClient.builder().apiKey(secrets.require(this.key.secret())).timeout(this.timeout).maxRetries(this.attempts - 1);
        this.base.ifPresent(base -> client.baseUrl(base.toString()));
        var model = new AnthropicModel(client.build(), this.name);
        return this.web ? model.withWeb(this.sites.orElse(List.of()).toArray(String[]::new)) : model;
    }
}
