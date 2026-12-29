package com.noleme.flow.connect.module;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.regex.Pattern;

/**
 * A small picture of what a module is about, for a UI to draw in its own colours.
 *
 * @param path the lines to draw, as the {@code d} of an SVG path, in a square of 24 by 24
 */
public record Pictogram(@JsonValue String path)
{
    private static final Pattern PATH = Pattern.compile("[Mm][MmLlHhVvCcSsQqTtAaZz\\d\\s,.-]+");

    public Pictogram
    {
        if (!PATH.matcher(path).matches())
            throw new IllegalArgumentException("path isn't one of SVG: " + path);
    }
}
