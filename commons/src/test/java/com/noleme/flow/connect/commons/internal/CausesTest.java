package com.noleme.flow.connect.commons.internal;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CausesTest
{
    @Test
    void aCauseIsFoundWhateverItIsUnder()
    {
        var timeout = new HttpTimeoutException("request timed out");
        var closed = new IOException("closed", new IOException("connection closed locally", timeout));
        assertEquals(Optional.of(timeout), Causes.find(timeout, HttpTimeoutException.class));
        assertEquals(Optional.of(timeout), Causes.find(closed, HttpTimeoutException.class));
        assertEquals(Optional.of(closed), Causes.find(closed, IOException.class));
        assertEquals(Optional.empty(), Causes.find(new IOException("closed", new IOException("Connection reset")), HttpTimeoutException.class));
    }
}
