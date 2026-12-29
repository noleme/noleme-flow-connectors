package com.noleme.flow.connect.module.step;

import com.noleme.flow.actor.transformer.Transformer;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Reads the time of an item, such as {@code 2026-12-26T08:00:00Z}, or {@code 2026-12-26} for the start of that day in UTC.
 */
public record FlowReadTime<I>(String field) implements Transformer<I, Instant>
{
    @Override
    public Instant transform(I item)
    {
        var text = FlowReadField.of(item, this.field).asString();
        return text.indexOf('T') < 0 ? LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant() : Instant.parse(text);
    }
}
