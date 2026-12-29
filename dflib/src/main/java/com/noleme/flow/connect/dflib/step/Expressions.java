package com.noleme.flow.connect.dflib.step;

import org.dflib.ql.QLParserException;

import java.util.function.Supplier;

/**
 * The expressions of DFLib, as the settings of a step have them.
 */
final class Expressions
{
    static final String TYPED = ". Give the type of columns that aren't text, as in `long(amount)`, `decimal(price)` or `date(day)`, except to test for null, as in `amount = null`. To look for a number in a list, write `castAsInt(code) in (1, 2)`";
    /* What DFLib does */
    static final String NOTHING = ". Without any value, the minimum, maximum and median are 0 for `long(x)` and `double(x)`, and empty for `decimal(x)`";

    private Expressions() {}

    /** The parser tells where, as in line 1:7. */
    static <T> T parsed(Supplier<T> parser)
    {
        try {
            return parser.get();
        }
        catch (QLParserException e) {
            throw new IllegalArgumentException("can't be read: " + e.getMessage(), e);
        }
    }
}
