package com.noleme.flow.playground.engine.workspace;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.regex.Pattern;

/**
 * What a workspace is told by in a small space: one or two letters, or the name of a pictogram, which the page draws. If it is
 * empty, that is the letters of its name. A color may follow, by its name, as in {@code truck:teal}. The page knows the pictograms and the colors.
 */
public record Badge(@JsonValue String told)
{
    /* Before what is made with it */
    private static final Pattern TOLD = Pattern.compile("([\\p{L}\\p{N}]{0,2}|[a-z-]{3,30})(:[a-z]{3,20})?");
    public static final Badge NONE = new Badge("");

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public Badge
    {
        if (!TOLD.matcher(told).matches())
            throw new IllegalArgumentException("a badge is one or two letters, or the name of a pictogram, then maybe a color, as in truck:teal: " + told);
    }
}
