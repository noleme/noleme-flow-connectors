package com.noleme.flow.playground.engine;

import java.util.regex.Pattern;

/** What a flow or a workspace can't be named. */
public final class InvalidName extends RuntimeException
{
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} _.-]{0,79}");

    private static final int LONGEST_TITLE = 80;

    private InvalidName(String message)
    {
        super(message);
    }

    public static String checked(String name)
    {
        if (name == null || !NAME.matcher(name).matches())
            throw new InvalidName("A name has letters, digits, spaces, dots, - and _, and starts with a letter or a digit");
        return name;
    }

    /** Nothing is found by a title: it can be any words. Without the spaces around them. */
    public static String checkedTitle(String title)
    {
        var bare = title == null ? "" : title.strip();
        if (bare.isEmpty() || bare.length() > LONGEST_TITLE || bare.chars().anyMatch(Character::isISOControl))
            throw new InvalidName("A title has 1 to " + LONGEST_TITLE + " characters, on one line");
        return bare;
    }
}
