package com.noleme.flow.connect.samples;

import java.time.Instant;

public record Order(String id, String customer, long amount, Instant at) {}
