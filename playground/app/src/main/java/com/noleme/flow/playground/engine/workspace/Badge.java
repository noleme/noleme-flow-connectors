package com.noleme.flow.playground.engine.workspace;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.regex.Pattern;

/**
 * What a workspace is told by in a small space: one or two letters, or the name of a pictogram, which the page draws. If it is
 * empty, that is the letters of its name.
 */
public record Badge(@JsonValue String told)
{
    /* Before what is made with it */
    private static final Pattern LETTERS_OR_PICTOGRAM = Pattern.compile("[\\p{L}\\p{N}]{0,2}|[a-z-]{3,30}");
    public static final Badge NONE = new Badge("");

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public Badge
    {
        if (!LETTERS_OR_PICTOGRAM.matcher(told).matches())
            throw new IllegalArgumentException("a badge is one or two letters, or the name of a pictogram: " + told);
    }
}
