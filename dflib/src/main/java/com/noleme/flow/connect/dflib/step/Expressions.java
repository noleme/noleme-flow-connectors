package com.noleme.flow.connect.dflib.step;

import com.noleme.flow.connect.module.settings.Inputs;
import org.dflib.ql.QLParserException;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The expressions of DFLib, as the settings of a step have them.
 */
final class Expressions
{
    static final String TYPED = ". Give the type of columns that aren't text, as in `long(amount)`, `decimal(price)` or `date(day)`, except to test for null, as in `amount = null`. To look for a number in a list, write `castAsInt(code) in (1, 2)`";
    /* What DFLib does */
    static final String NOTHING = ". Without any value, the minimum, maximum and median are 0 for `long(x)` and `double(x)`, and empty for `decimal(x)`";

    /* What an expression has between quotes, where two of them are one */
    private static final Pattern PART = Pattern.compile("'(?:[^']++|'')*+'|`(?:[^`]++|``)*+`|\\$\\$\\{|\\$\\{[^{}]*}");

    private Expressions() {}

    /**
     * An expression with inputs in it, each of them as a value: it can't change what the expression does.
     *
     * @param inputs by key. A key that isn't there stays as it is written
     * @throws IllegalArgumentException if a text isn't between quotes
     */
    static String filled(String expression, Map<String, Object> inputs)
    {
        return PART.matcher(expression).replaceAll(part -> Matcher.quoteReplacement(Inputs.fill(part.group(), inputs, switch (part.group().charAt(0)) {
            case '\'' -> input -> single(input).replace("'", "''");
            case '`' -> input -> single(input).replace("`", "``");
            default -> input -> bare(part.group(), input);
        })));
    }

    private static String bare(String written, Object input)
    {
        if (input instanceof Number || input instanceof Boolean)
            return Inputs.text(input);
        throw new IllegalArgumentException("has " + written + ", which isn't a number: write '" + written + "' for a value, or `" + written + "` for the name of a column");
    }

    private static String single(Object input)
    {
        if (input instanceof Collection<?> || input instanceof Map<?, ?>)
            throw new IllegalArgumentException("has a list or an object as an input, and an expression only takes single values");
        return Inputs.text(input);
    }

    /** The parser tells where, as in line 1:7. */
    static <T> T parsed(Function<String, T> parser, String expression)
    {
        try {
            return parser.apply(expression);
        }
        catch (QLParserException e) {
            throw new IllegalArgumentException("can't be read: " + e.getMessage(), e);
        }
    }
}
