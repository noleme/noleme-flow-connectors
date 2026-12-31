package com.noleme.flow.connect.module.item;

import com.noleme.flow.DeadLetter;
import com.noleme.flow.actor.transformer.Transformer;

import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What an error branch of a step gives.
 *
 * @param error the text of the failure: see {@link #told}
 * @param value what the step was given, the first of them for a step that takes several. A table is the list of its rows. Null for a step that takes
 *              nothing, and for a content, which can't be read twice
 */
public record Failed(String error, Object value)
{
    /* A cause can lead back to itself */
    private static final int DEEPEST = 20;

    public static Failed of(DeadLetter<?> letter)
    {
        var value = letter.value() instanceof AutoCloseable ? null : letter.value();
        return new Failed(told(letter.cause()), Items.rows(value).<Object>map(Rows::all).orElse(value));
    }

    /**
     * What a branch takes, for {@code step.failures(Failed.matching("returned 404"))}.
     *
     * @param pattern a regular expression, to find in the text of the failure
     */
    public static Transformer<Exception, Boolean> matching(String pattern)
    {
        var matching = Pattern.compile(pattern);
        return failure -> matching.matcher(told(failure)).find();
    }

    /** Tells a failure with what is behind it, which can be the only part to say why: a pool can't connect, because the server isn't there. */
    public static String told(Throwable failure)
    {
        var told = new StringBuilder(failure.toString());
        Stream.iterate(failure, Objects::nonNull, Throwable::getCause)
            .limit(DEEPEST)
            /* Many repeat the message of their cause */
            .filter(cause -> told.indexOf(cause.getMessage() == null ? cause.toString() : cause.getMessage()) < 0)
            .forEach(cause -> told.append(", because of ").append(cause))
        ;
        return told.toString();
    }
}
