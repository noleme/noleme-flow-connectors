package com.noleme.flow.connect.module.internal.code;

import com.noleme.flow.connect.module.internal.check.Piece;
import com.noleme.flow.connect.module.internal.code.Conversions.Expression;

import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The settings of a step that name an input, as in {@code crawled/${day}.csv}: they are written with what has its value, rather than with
 * the value that they were checked with.
 */
final class NamedInputs
{
    private final Map<String, List<Piece>> left;
    private final Map<String, Expression> inputs;
    private final Conversions conversions;

    /**
     * @param settings what they are made of, by where they are in the step
     * @param inputs what has the value of each, by key
     */
    NamedInputs(Map<String, List<Piece>> settings, Map<String, Expression> inputs, Conversions conversions)
    {
        this.left = new LinkedHashMap<>(settings);
        this.inputs = inputs;
        this.conversions = conversions;
    }

    /**
     * @param path where a setting is in the step
     * @return empty if it names no input
     */
    Optional<String> at(String path, Type type)
    {
        return Optional.ofNullable(this.left.remove(path)).map(pieces -> this.conversions.of(this.expressionOf(pieces), type));
    }

    /** What has the value of an input that a step takes apart from the settings which name it: the value itself, whatever its type. */
    String apart(List<String> paths, String key)
    {
        paths.forEach(this.left::remove);
        return this.inputs.get(key).text();
    }

    /** Whether a setting, or one that is in it, names an input. */
    boolean isUnder(String path)
    {
        return this.left.keySet().stream().anyMatch(one -> one.equals(path) || one.startsWith(path + ".") || one.startsWith(path + "["));
    }

    private Expression expressionOf(List<Piece> pieces)
    {
        if (pieces.size() == 1 && pieces.getFirst() instanceof Piece.Key(var key))
            return this.inputs.get(key);
        /* Two numbers would be added */
        boolean isOfTexts = pieces.stream().limit(2).anyMatch(this::isText);
        return new Expression((isOfTexts ? "" : "\"\" + ") + pieces.stream().map(piece -> switch (piece) {
            case Piece.Text(var text) -> JavaValues.text(text);
            case Piece.Key(var key) -> this.inputs.get(key).text();
        }).collect(Collectors.joining(" + ")), JavaTypes.STRING);
    }

    private boolean isText(Piece piece)
    {
        return switch (piece) {
            case Piece.Text _ -> true;
            case Piece.Key(var key) -> this.inputs.get(key).type().raw() == String.class;
        };
    }

    /**
     * Without this, a setting that no one asked for would be written with the default of its input.
     *
     * @throws IllegalArgumentException if one is left
     */
    void requireAllWritten()
    {
        this.left.keySet().stream().findFirst().ifPresent(path -> {
            throw new IllegalArgumentException("names an input in " + path + ", which can't be written in Java yet");
        });
    }
}
