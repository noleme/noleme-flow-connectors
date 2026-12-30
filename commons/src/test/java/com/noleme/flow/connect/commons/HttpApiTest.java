package com.noleme.flow.connect.commons;

import com.noleme.flow.connect.commons.HttpApi.Header;
import com.noleme.flow.connect.commons.HttpApi.Key;
import com.noleme.flow.connect.commons.HttpApi.Login;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.settings.Secret;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpApiTest
{
    private static final Duration LONG = Duration.ofMinutes(1);

    /* A path can come from the answer of a server */
    @Test
    void aStepStaysUnderTheAddressOfItsConnection() throws Exception
    {
        try (var api = new HttpSession(HttpClient.newHttpClient(), Optional.of(URI.create("https://partner.example/api/")), Map.of("Accept", "text/csv"), LONG)) {
            assertEquals("https://partner.example/api/products?page=2", api.get("products?page=2").uri().toString());
            assertEquals("https://partner.example/api/products", api.get("https://partner.example/api/products").uri().toString());
            assertEquals("text/csv", api.get("rates").headers().firstValue("Accept").orElseThrow());
            for (var path : List.of("/admin", "../admin", "https://evil.example/api/x"))
                assertThrows(IOException.class, () -> api.get(path), path);
        }
        try (var any = new HttpSession(HttpClient.newHttpClient(), Optional.empty(), Map.of(), LONG)) {
            assertEquals("https://partner.example/rates", any.get("https://partner.example/rates").uri().toString());
            assertThrows(IllegalArgumentException.class, () -> any.get("rates"));
        }
    }

    @Test
    void aRequestTellsWhoSendsIt()
    {
        SecretResolver secrets = key -> Optional.of("the " + key);
        var base = Optional.of(URI.create("https://partner.example/"));
        var token = Optional.of(new Secret("TOKEN"));
        var login = Optional.of(new Login("me", new Secret("PASSWORD")));
        var key = Optional.of(new Key("X-Shop", new Secret("KEY")));

        assertEquals(
            Map.of("User-Agent", "shop", "authorization", "Bearer the TOKEN", "X-Shop", "the KEY", "Accept", "text/csv", "X-Version", "2"),
            new HttpApi(base, Optional.empty(), token, Optional.empty(), key, Optional.of("text/csv"), Optional.of(List.of(new Header("authorization", "mine"), new Header("X-Version", "2"))), "shop", LONG, LONG).headers(secrets)
        );
        /* As RFC 7617 writes "me:the PASSWORD" */
        assertEquals(
            Map.of("User-Agent", "shop", "Authorization", "Basic bWU6dGhlIFBBU1NXT1JE"),
            new HttpApi(base, Optional.empty(), Optional.empty(), login, Optional.empty(), Optional.empty(), Optional.empty(), "shop", LONG, LONG).headers(secrets)
        );

        assertThrows(IllegalArgumentException.class, () -> new HttpApi(base, Optional.empty(), token, login, Optional.empty(), Optional.empty(), Optional.empty(), "shop", LONG, LONG));
        /* It would be sent to any address */
        assertThrows(IllegalArgumentException.class, () -> new HttpApi(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), key, Optional.empty(), Optional.empty(), "shop", LONG, LONG));
        assertThrows(IllegalArgumentException.class, () -> new HttpApi(Optional.empty(), Optional.empty(), Optional.empty(), login, Optional.empty(), Optional.empty(), Optional.empty(), "shop", LONG, LONG));
    }
}
