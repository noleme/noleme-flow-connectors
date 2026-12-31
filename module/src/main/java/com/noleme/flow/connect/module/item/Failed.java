package com.noleme.flow.connect.module.item;

import com.noleme.flow.DeadLetter;
import com.noleme.flow.actor.transformer.Transformer;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What an error branch of a step gives.
 *
 * @param error the text of the failure: see {@link #told}
 * @param value what the step was given, the first of them for a step that takes several. A table is the list of its rows, and bytes are a text if
 *              they can be. Null for a step that takes nothing, and for a content, which can't be read twice
 */
public record Failed(String error, Object value)
{
    /* A cause can lead back to itself */
    private static final int DEEPEST = 20;

    public static Failed of(DeadLetter<?> letter)
    {
        return new Failed(told(letter.cause()), switch (letter.value()) {
            case null -> null;
            case AutoCloseable _ -> null;
            case byte[] bytes -> readable(bytes);
            case Object value -> Items.rows(value).<Object>map(Rows::all).orElse(value);
        });
    }

    /** In JSON, bytes are in base64: nobody would see what is wrong with a record. */
    private static Object readable(byte[] bytes)
    {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
        catch (CharacterCodingException _) {
            return bytes;
        }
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

    /**
     * What a branch takes, for {@code step.failures(Failed.ofType("ConnectException"))}. An exception that another one wraps is found too,
     * unlike with {@code step.failures(ConnectException.class)}.
     *
     * @param name that of the class or of a parent of it, with its package or without
     */
    public static Transformer<Exception, Boolean> ofType(String name)
    {
        return failure -> causes(failure)
            .flatMap(cause -> Stream.<Class<?>>iterate(cause.getClass(), Objects::nonNull, Class::getSuperclass))
            .anyMatch(type -> type.getName().equals(name) || type.getSimpleName().equals(name))
        ;
    }

    /** The failure, then what is behind it. */
    private static Stream<Throwable> causes(Throwable failure)
    {
        return Stream.iterate(failure, Objects::nonNull, Throwable::getCause).limit(DEEPEST);
    }

    /** Tells a failure with what is behind it, which can be the only part to say why: a pool can't connect, because the server isn't there. */
    public static String told(Throwable failure)
    {
        var told = new StringBuilder(failure.toString());
        causes(failure)
            /* Many repeat the message of their cause */
            .filter(cause -> told.indexOf(cause.getMessage() == null ? cause.toString() : cause.getMessage()) < 0)
            .forEach(cause -> told.append(", because of ").append(cause))
        ;
        return told.toString();
    }
}
