package com.noleme.flow.playground.api.access;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GateTest
{
    @ParameterizedTest
    @CsvSource({"127.0.0.1, true", "localhost, true", "::1, true", "0.0.0.0, false", "::, false", "192.168.1.12, false"})
    void itKnowsWhoCanReachAnAddress(String host, boolean isOnlyHere)
    {
        assertEquals(isOnlyHere, Gate.isOnlyHere(host));
    }
}
