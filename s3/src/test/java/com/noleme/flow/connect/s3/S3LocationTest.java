package com.noleme.flow.connect.s3;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class S3LocationTest
{
    @Test
    void fromAUri()
    {
        assertEquals(new S3Location("orders", "2026/12/a b%20c.json"), S3Location.of("s3://orders/2026/12/a b%20c.json"));
        assertEquals(new S3Location("orders", ""), S3Location.of("s3://orders"));
        assertEquals(new S3Location("orders", ""), S3Location.of("s3://orders/"));
        assertEquals("s3://orders/a/b", new S3Location("orders", "a/b").toString());
    }

    @ParameterizedTest @ValueSource(strings = {"orders/a", "https://orders/a", "s3:///a", ""})
    void whatIsNotALocation(String uri)
    {
        assertThrows(IllegalArgumentException.class, () -> S3Location.of(uri));
    }
}
