package com.noleme.flow.connect.wikidata;

/**
 * What Wikidata answers with.
 */
public sealed interface Term
{
    /** @param id such as {@code Q42} for an item, or {@code P31} for a property */
    record Entity(String id) implements Term {}

    /** @param language such as {@code en}. Empty for one that isn't in a language, such as a code or a date */
    record Text(String text, String language) implements Term {}

    /** @param value a number, a boolean, or a place, which has a {@code latitude} and a {@code longitude} */
    record Value(Object value) implements Term {}
}
