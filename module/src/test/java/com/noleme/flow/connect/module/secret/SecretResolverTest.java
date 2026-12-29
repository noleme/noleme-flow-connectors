package com.noleme.flow.connect.module.secret;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SecretResolverTest
{
    @Test
    void aVariableIsReadUnderThePrefixOnly()
    {
        var variables = new EnvironmentSecretResolver("FLOW_SECRET_", Map.of("FLOW_SECRET_SHOP", "s3cret", "FLOW_SECRET_EMPTY", " ", "DATABASE_PASSWORD", "of the application")::get);
        assertEquals("s3cret", variables.require("SHOP"));
        assertEquals(Optional.empty(), variables.find("EMPTY"));
        assertEquals(Optional.empty(), variables.find("DATABASE_PASSWORD"));
        assertThrows(IllegalArgumentException.class, () -> new EnvironmentSecretResolver(""));
    }

    @Test
    void aFileIsReadInItsDirectoryOnly(@TempDir Path directory) throws Exception
    {
        var secrets = Files.createDirectory(directory.resolve("secrets"));
        Files.writeString(secrets.resolve("SHOP"), "s3cret \n");
        Files.writeString(secrets.resolve("EMPTY"), "\n");
        Files.writeString(directory.resolve("outside"), "of the application");
        var files = new DirectorySecretResolver(secrets);
        assertEquals("s3cret", files.require("SHOP"));
        for (var key : List.of("EMPTY", "NOPE", "..", "../outside", directory.resolve("outside").toString(), ""))
            assertEquals(Optional.empty(), files.find(key), key);
        assertEquals(Optional.empty(), new DirectorySecretResolver(directory.resolve("nope")).find("SHOP"));
    }

    @Test
    void theFirstThatHasItGivesIt()
    {
        var both = new CompositeSecretResolver(List.of(
            key -> Optional.ofNullable(Map.of("A", "first").get(key)),
            key -> Optional.ofNullable(Map.of("A", "second", "B", "second").get(key))
        ));
        assertEquals("first", both.require("A"));
        assertEquals("second", both.require("B"));
        assertEquals("there is no secret C", assertThrows(IllegalArgumentException.class, () -> both.require("C")).getMessage());
    }
}
