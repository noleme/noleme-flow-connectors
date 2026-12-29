package com.noleme.flow.playground.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * What the rows of a query have in common, with the values that it is written with.
 */
public final class Conditions
{
    private final List<String> all = new ArrayList<>();
    private final List<Object> values = new ArrayList<>();

    public Conditions and(String condition, Object... values)
    {
        this.all.add(condition);
        this.values.addAll(List.of(values));
        return this;
    }

    /** Only if there is a value. */
    public <T> Conditions and(String condition, Optional<T> asked, Function<T, Object> value)
    {
        asked.ifPresent(one -> this.and(condition, value.apply(one)));
        return this;
    }

    public String where()
    {
        return this.all.isEmpty() ? "" : " where " + String.join(" and ", this.all);
    }

    /**
     * What a value has to be like for this to be a part of it, with {@code like ? escape '!'}, once it's in small letters.
     */
    /* shortcut: SQLite only knows the capitals of ASCII: "é" doesn't find "É" there, until names need it */
    public static String containing(String part)
    {
        return "%" + part.strip().toLowerCase(Locale.ROOT).replaceAll("[!%_]", "!$0") + "%";
    }

    /** @param others those that the query has after its conditions */
    public Object[] values(Object... others)
    {
        return Stream.concat(this.values.stream(), Stream.of(others)).toArray();
    }
}
