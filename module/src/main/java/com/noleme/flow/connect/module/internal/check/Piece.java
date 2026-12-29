package com.noleme.flow.connect.module.internal.check;

/** What a setting that names an input is made of: {@code reports/${name}.csv} is a text, a key, and another text. */
public sealed interface Piece
{
    record Text(String text) implements Piece {}

    /** @param key that of an input */
    record Key(String key) implements Piece {}
}
