package com.noleme.flow.connect.commons.internal;

import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.Inputs;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A setting with parts of a value in it: {@code {}} is the value, and {@code {name}} one of its fields.
 */
public record Filled(String text)
{
    private static final Pattern PART = Pattern.compile("\\{([\\w.-]*)}");

    /** The inputs of a path, each of them as one part of it, whatever it has in it. Alone, one is the path. */
    public static String withInputs(String path, Map<String, Object> inputs)
    {
        return Inputs.fill(path, inputs, input -> path.strip().matches("\\$\\{[^{}]*}") ? Inputs.text(input) : input instanceof Collection<?> all
            ? Items.asTexts(all).stream().map(Filled::encoded).collect(Collectors.joining(","))
            : encoded(Inputs.text(input)))
        ;
    }

    /** In a path, a value stays one part of it, whatever it has in it. Alone, it is the path. */
    public String asPath(Object value)
    {
        return this.text.equals("{}") ? value.toString() : this.with(value, Filled::encoded);
    }

    public String asText(Object value)
    {
        return this.with(value, UnaryOperator.identity());
    }

    public static String encoded(String part)
    {
        return URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String with(Object value, UnaryOperator<String> written)
    {
        return PART.matcher(this.text).replaceAll(part -> Matcher.quoteReplacement(part.group(1).isEmpty() ? written.apply(value.toString()) : fieldOf(value, part.group(1), written)));
    }

    private static String fieldOf(Object value, String field, UnaryOperator<String> written)
    {
        var items = Items.each(value);
        if (items.isEmpty())
            throw new IllegalArgumentException("there is nothing to take " + field + " from: the table or the list is empty");
        return items.stream().map(item -> written.apply(Items.requireKey(item, field))).collect(Collectors.joining(","));
    }
}
