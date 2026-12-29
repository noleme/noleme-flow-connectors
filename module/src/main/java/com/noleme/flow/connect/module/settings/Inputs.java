package com.noleme.flow.connect.module.settings;

import com.noleme.flow.connect.module.item.Items;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts inputs in a text that a step takes apart from them: see {@link InputsOf}.
 */
public final class Inputs
{
    private static final Pattern REFERENCE = Pattern.compile("\\$\\$\\{|\\$\\{([^{}]*)}");

    private Inputs() {}

    /**
     * @param text where {@code ${key}} is an input, and {@code $${key}} is that text without a dollar
     * @param inputs by key. A key that isn't there stays as it is written
     * @param written what an input becomes there, for it to be nothing else than a value
     */
    public static String fill(String text, Map<String, Object> inputs, Function<Object, String> written)
    {
        return REFERENCE.matcher(text).replaceAll(found -> Matcher.quoteReplacement(found.group(1) == null ? "${"
            : inputs.containsKey(found.group(1).strip()) ? written.apply(inputs.get(found.group(1).strip()))
            : found.group()));
    }

    /** An input as a text. A whole number is written as one, however it was typed. */
    public static String text(Object input)
    {
        return switch (input) {
            case BigDecimal number when number.stripTrailingZeros().scale() <= 0 -> number.toBigInteger().toString();
            case BigDecimal number -> number.toPlainString();
            case Map<?, ?> _, Collection<?> _ -> Items.json(input).toString();
            case null, default -> String.valueOf(input);
        };
    }
}
