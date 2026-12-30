package com.noleme.flow.connect.commons.internal;

import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.Inputs;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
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
        if (path.strip().matches("\\$\\{[^{}]*}"))
            return Inputs.fill(path, inputs, Inputs::text);
        return inPath(path, (side, checked) -> Inputs.fill(side, inputs, input -> checked.apply(input instanceof Collection<?> all
            ? Items.asTexts(all).stream().map(Filled::encoded).collect(Collectors.joining(","))
            : encoded(Inputs.text(input))
        )));
    }

    /** In a path, a value stays one part of it, whatever it has in it. Alone, it is the path. */
    public String asPath(Object value)
    {
        if (this.text.equals("{}"))
            return value.toString();
        return inPath(this.text, (side, checked) -> new Filled(side).with(value, one -> checked.apply(encoded(one))));
    }

    /* In a query, a value can be anything */
    private static String inPath(String path, BiFunction<String, UnaryOperator<String>, String> fill)
    {
        int query = path.contains("?") ? path.indexOf('?') : path.length();
        return fill.apply(path.substring(0, query), value -> requirePart(path, value)) + fill.apply(path.substring(query), UnaryOperator.identity());
    }

    /* Encoding leaves these as they are: customers/../orders is orders, and orders/ is all of them */
    private static String requirePart(String path, String value)
    {
        if (List.of("", ".", "..").contains(value))
            throw new IllegalArgumentException("a value in the path " + path + " is '" + value + "', which would lead to another address");
        return value;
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
