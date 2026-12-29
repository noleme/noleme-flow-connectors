package com.noleme.flow.playground.engine;

import java.util.List;

/**
 * Some of the items of a list.
 *
 * @param total how many the list has
 */
public record Page<T>(List<T> items, int total)
{
    public enum Order { ASC, DESC }

    /**
     * Which ones to read.
     *
     * @param number from 1. One that is after the last has no items
     * @param size {@value #LARGEST} at most
     */
    public record Wanted(int number, int size)
    {
        public static final int LARGEST = 250;

        public Wanted
        {
            number = Math.max(1, number);
            size = Math.clamp(size, 1, LARGEST);
        }

        /** How many come before the first of them. */
        public long before()
        {
            return (this.number - 1L) * this.size;
        }
    }
}
