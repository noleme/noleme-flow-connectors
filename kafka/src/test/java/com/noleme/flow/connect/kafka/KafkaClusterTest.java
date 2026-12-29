package com.noleme.flow.connect.kafka;

import com.noleme.flow.connect.kafka.KafkaCluster.Certificates;
import com.noleme.flow.connect.kafka.KafkaCluster.Compression;
import com.noleme.flow.connect.kafka.KafkaCluster.Login;
import com.noleme.flow.connect.kafka.KafkaCluster.Mechanism;
import com.noleme.flow.connect.kafka.KafkaTopic.Start;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.common.config.types.Password;
import org.apache.kafka.common.security.JaasContext;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class KafkaClusterTest
{
    private static final SecretResolver NO_SECRETS = _ -> Optional.empty();

    @Test
    void aLoginIsWrittenAsKafkaReadsIt()
    {
        SecretResolver secrets = _ -> Optional.of("p\"a\\ss; word=\"x");
        var settings = cluster(Optional.of(new Login("me", new Secret("PASSWORD"), Mechanism.SCRAM_SHA_512)), true, Optional.empty(), Duration.ofMinutes(1)).settings(secrets);
        assertEquals("SASL_SSL", settings.get("security.protocol"));
        assertEquals("SCRAM-SHA-512", settings.get("sasl.mechanism"));
        var login = JaasContext.loadClientContext(Map.of("sasl.jaas.config", new Password((String) settings.get("sasl.jaas.config")))).configurationEntries().getFirst();
        assertEquals(Map.of("username", "me", "password", "p\"a\\ss; word=\"x"), login.getOptions());
        assertEquals("org.apache.kafka.common.security.scram.ScramLoginModule", login.getLoginModuleName());

        assertEquals(Map.of("bootstrap.servers", "localhost:1", "security.protocol", "PLAINTEXT", "request.timeout.ms", 30_000), cluster(Duration.ofMinutes(1)).settings(NO_SECRETS));
    }

    /* The client refuses a time limit that is shorter than those that it is made of */
    @ParameterizedTest
    @ValueSource(strings = { "PT0.01S", "PT1S", "PT1M", "PT1H" })
    void theClientsTakeAnyTimeLimit(Duration timeout)
    {
        open(cluster(timeout), NO_SECRETS);
        assertThrows(IllegalArgumentException.class, () -> cluster(timeout.negated()));
    }

    @Test
    void theClientsReadTheCertificates(@TempDir Path directory) throws Exception
    {
        var made = Certificate.make(directory);
        SecretResolver secrets = key -> Optional.of(key.equals("KEY") ? made.key() : made.certificate());
        var certificate = Optional.of(new Secret("CERTIFICATE"));
        var key = Optional.of(new Secret("KEY"));
        open(cluster(Optional.empty(), true, Optional.of(new Certificates(certificate, certificate, key)), Duration.ofMinutes(1)), secrets);
        open(cluster(Optional.empty(), true, Optional.of(new Certificates(certificate, Optional.empty(), Optional.empty())), Duration.ofMinutes(1)), secrets);

        assertThrows(IllegalArgumentException.class, () -> new Certificates(certificate, certificate, Optional.empty()));
        /* They would be left out in silence */
        assertThrows(IllegalArgumentException.class, () -> cluster(Optional.empty(), false, Optional.of(new Certificates(certificate, Optional.empty(), Optional.empty())), Duration.ofMinutes(1)));
    }

    @Test
    void aTopicTellsHowItIsRead()
    {
        var reading = cluster(Duration.ofSeconds(5)).reading(Map.of(), new KafkaTopic("orders", "totals", Start.LATEST, Optional.empty(), true, Duration.ZERO, 1, 50, Duration.ZERO));
        assertEquals(Map.of("group.id", "totals", "auto.offset.reset", "latest", "max.poll.records", 50, "default.api.timeout.ms", 5_000), reading);
    }

    private static KafkaCluster cluster(Duration timeout)
    {
        return cluster(Optional.empty(), false, Optional.empty(), timeout);
    }

    private static KafkaCluster cluster(Optional<Login> login, boolean tls, Optional<Certificates> certificates, Duration timeout)
    {
        return new KafkaCluster("localhost:1", login, tls, certificates, timeout, Compression.ZSTD, Optional.empty());
    }

    /** The clients check their settings, and read the certificates, before they look for a broker. */
    private static void open(KafkaCluster cluster, SecretResolver secrets)
    {
        var settings = cluster.settings(secrets);
        var topic = new KafkaTopic("orders", "totals", Start.EARLIEST, Optional.empty(), true, Duration.ZERO, 1, 500, Duration.ZERO);
        try (
            var _ = new KafkaConsumer<>(cluster.reading(settings, topic), new ByteArrayDeserializer(), new ByteArrayDeserializer());
            var producer = new KafkaProducer<>(cluster.sending(settings), new ByteArraySerializer(), new ByteArraySerializer())
        ) {
            producer.close(Duration.ZERO);
        }
    }

    /** Signed by itself, in PEM. */
    private record Certificate(String certificate, String key)
    {
        private static final String PASSWORD = "made-up";

        static Certificate make(Path directory) throws Exception
        {
            var file = directory.resolve("client.p12");
            var command = List.of(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-keyalg", "EC", "-alias", "client", "-dname", "CN=client", "-storepass", PASSWORD, "-keystore", file.toString());
            assertEquals(0, new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor());
            var store = KeyStore.getInstance(file.toFile(), PASSWORD.toCharArray());
            return new Certificate(pem("CERTIFICATE", store.getCertificate("client").getEncoded()), pem("PRIVATE KEY", store.getKey("client", PASSWORD.toCharArray()).getEncoded()));
        }

        private static String pem(String type, byte[] content)
        {
            return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder().encodeToString(content) + "\n-----END " + type + "-----\n";
        }
    }
}
