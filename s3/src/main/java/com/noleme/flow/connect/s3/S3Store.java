package com.noleme.flow.connect.s3;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * Where a store is, and how to log in to it, with the names of the secrets rather than their values.
 */
public record S3Store(
    @JsonPropertyDescription("The address of the store, if it isn't Amazon S3") Optional<URI> endpoint,
    @JsonProperty(defaultValue = "us-east-1") String region,
    @JsonPropertyDescription("The access key. If empty, Amazon S3 uses the credentials of this machine, and other stores are read anonymously") Optional<Secret> accessKey,
    Optional<Secret> secretKey,
    @JsonPropertyDescription("The session token that comes with temporary keys") Optional<Secret> sessionToken,
    @JsonPropertyDescription("The time limit for a request, with its retries. No limit if empty") Optional<Duration> timeout
)
{
    public S3Store
    {
        if (accessKey.isPresent() != secretKey.isPresent())
            throw new IllegalArgumentException("accessKey and secretKey go together");
        if (sessionToken.isPresent() && accessKey.isEmpty())
            throw new IllegalArgumentException("sessionToken goes with accessKey and secretKey");
    }

    public S3Client open(SecretResolver secrets)
    {
        var client = this.endpoint.map(FlowS3::compatible).orElseGet(S3Client::builder).region(Region.of(this.region));
        if (this.accessKey.isPresent())
        {
            var accessKey = secrets.require(this.accessKey.get().secret());
            var secretKey = secrets.require(this.secretKey.orElseThrow().secret());
            client.credentialsProvider(StaticCredentialsProvider.create(this.sessionToken
                .<AwsCredentials>map(token -> AwsSessionCredentials.create(accessKey, secretKey, secrets.require(token.secret())))
                .orElseGet(() -> AwsBasicCredentials.create(accessKey, secretKey))
            ));
        }
        else if (this.endpoint.isPresent())
            client.credentialsProvider(AnonymousCredentialsProvider.create());
        this.timeout.ifPresent(timeout -> client.overrideConfiguration(override -> override.apiCallTimeout(timeout)));
        return client.build();
    }
}
