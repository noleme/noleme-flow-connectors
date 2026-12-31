package com.noleme.flow.connect.commons.internal;

import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/** What is behind a failure. */
public final class Causes
{
    private Causes() {}

    /** The first one of that type: the failure itself, or what caused it, however deep. */
    public static <E extends Throwable> Optional<E> find(Throwable failure, Class<E> type)
    {
        return Stream.iterate(failure, Objects::nonNull, Throwable::getCause).filter(type::isInstance).map(type::cast).findFirst();
    }
}
