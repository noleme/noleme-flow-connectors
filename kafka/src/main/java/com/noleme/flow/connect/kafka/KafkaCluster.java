package com.noleme.flow.connect.kafka;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.common.serialization.ByteArraySerializer;

import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.apache.kafka.clients.CommonClientConfigs.REQUEST_TIMEOUT_MS_CONFIG;

/**
 * Where the brokers of a cluster are, and how to log in to them, with the names of the secrets rather than their values.
 */
public record KafkaCluster(
    @JsonPropertyDescription("The addresses of some brokers, such as `localhost:9092`. Separate them with commas") String servers,
    @JsonPropertyDescription("The user that connects, if the brokers require one") Optional<Login> login,
    @JsonPropertyDescription("Connects to the brokers over TLS") @JsonProperty(defaultValue = "false") boolean tls,
    @JsonPropertyDescription("For TLS with a private authority, or with a certificate for each client") Optional<Certificates> certificates,
    @JsonPropertyDescription("How long to wait for brokers that don't answer, before the step fails") @JsonProperty(defaultValue = "PT1M") Duration timeout,
    @JsonPropertyDescription("How records are compressed when they are sent") @JsonProperty(defaultValue = "NONE") Compression compression,
    @JsonPropertyDescription("The name that brokers show in their logs, and use for quotas") Optional<String> clientId
)
{
    public enum Mechanism { PLAIN, SCRAM_SHA_256, SCRAM_SHA_512 }
    public enum Compression { NONE, GZIP, SNAPPY, LZ4, ZSTD }

    public record Login(
        String user,
        Secret password,
        @JsonPropertyDescription("The mechanism that the brokers require") @JsonProperty(defaultValue = "PLAIN") Mechanism mechanism
    ) {}
    public record Certificates(
        @JsonPropertyDescription("The certificate of the authority that signed those of the brokers, if it isn't a public one. In PEM format") Optional<Secret> authority,
        @JsonPropertyDescription("The certificate that identifies this client, if the brokers require one. In PEM format") Optional<Secret> client,
        @JsonPropertyDescription("The private key of the client's certificate. In PEM format, without a password") Optional<Secret> key
    )
    {
        public Certificates
        {
            if (client.isPresent() != key.isPresent())
                throw new IllegalArgumentException("client and key go together");
        }
    }

    public KafkaCluster
    {
        if (certificates.isPresent() && !tls)
            throw new IllegalArgumentException("certificates are only used with tls");
        if (!timeout.isPositive())
            throw new IllegalArgumentException("timeout has to be more than nothing");
    }

    /** It connects when a step first needs it. */
    public KafkaSession open(SecretResolver secrets)
    {
        var settings = this.settings(secrets);
        return new KafkaSession(
            topic -> FlowKafka.connect(this.reading(settings, topic), KafkaProperties.of(topic.idleAfter())),
            () -> new KafkaProducer<>(this.sending(settings), new ByteArraySerializer(), new ByteArraySerializer())
        );
    }

    Map<String, Object> settings(SecretResolver secrets)
    {
        var settings = new HashMap<String, Object>();
        settings.put("bootstrap.servers", this.servers);
        settings.put("security.protocol", (this.login.isPresent() ? "SASL_" : "") + (this.tls ? "SSL" : "PLAINTEXT"));
        /* Several fit in the time limit, so that one broker that is lost isn't enough to fail */
        settings.put(REQUEST_TIMEOUT_MS_CONFIG, Math.min((int) ConsumerConfig.configDef().defaultValues().get(REQUEST_TIMEOUT_MS_CONFIG), millis(this.timeout.dividedBy(2))));
        this.clientId.ifPresent(id -> settings.put("client.id", id));
        this.login.ifPresent(login -> {
            settings.put("sasl.mechanism", login.mechanism().name().replace('_', '-'));
            settings.put("sasl.jaas.config", (login.mechanism() == Mechanism.PLAIN ? "org.apache.kafka.common.security.plain.PlainLoginModule" : "org.apache.kafka.common.security.scram.ScramLoginModule")
                + " required username=" + quoted(login.user()) + " password=" + quoted(secrets.require(login.password().secret())) + ";");
        });
        this.certificates.flatMap(Certificates::authority).ifPresent(authority -> {
            settings.put("ssl.truststore.type", "PEM");
            settings.put("ssl.truststore.certificates", secrets.require(authority.secret()));
        });
        this.certificates.flatMap(Certificates::client).ifPresent(client -> {
            settings.put("ssl.keystore.type", "PEM");
            settings.put("ssl.keystore.certificate.chain", secrets.require(client.secret()));
            settings.put("ssl.keystore.key", secrets.require(this.certificates.flatMap(Certificates::key).orElseThrow().secret()));
        });
        return settings;
    }

    Map<String, Object> reading(Map<String, Object> settings, KafkaTopic topic)
    {
        var reading = new HashMap<>(settings);
        reading.put("group.id", topic.group());
        reading.put("auto.offset.reset", topic.start().name().toLowerCase(Locale.ROOT));
        reading.put("max.poll.records", topic.batch());
        reading.put("default.api.timeout.ms", millis(this.timeout));
        return reading;
    }

    Map<String, Object> sending(Map<String, Object> settings)
    {
        var sending = new HashMap<>(settings);
        sending.put("compression.type", this.compression.name().toLowerCase(Locale.ROOT));
        sending.put("max.block.ms", (long) millis(this.timeout));
        sending.put("delivery.timeout.ms", millis(this.timeout));
        return sending;
    }

    private static int millis(Duration duration)
    {
        return Math.toIntExact(duration.toMillis());
    }

    /** Otherwise a password with a quote in it would end there. */
    private static String quoted(String text)
    {
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
