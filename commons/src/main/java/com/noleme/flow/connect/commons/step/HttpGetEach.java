package com.noleme.flow.connect.commons.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.module.item.Items;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Asks for an address that is made from a value, and opens the answer.
 */
public record HttpGetEach<I>(
    HttpSession api,
    @JsonPropertyDescription("The path to request. `{}` is replaced with the value, as in `products/{}`, and `{name}` with one of its fields, as in `map?x={place.x}`. For a table or a list, `{name}` becomes all its values, as in `12,15,18`, so watch the length of the address") @JsonProperty(defaultValue = "{}") String path
) implements Transformer<I, InputStream>
{
    private static final Pattern PART = Pattern.compile("\\{([\\w.-]*)}");

    @Override
    public InputStream transform(I value) throws Exception
    {
        return this.api.open(this.pathOf(value));
    }

    /** In a path, a value stays one part of it, whatever it has in it. */
    private String pathOf(I value)
    {
        if (this.path.equals("{}"))
            return value.toString();
        return PART.matcher(this.path).replaceAll(part -> part.group(1).isEmpty() ? encoded(value.toString()) : fieldOf(value, part.group(1)));
    }

    private static String fieldOf(Object value, String field)
    {
        var items = Items.each(value);
        if (items.isEmpty())
            throw new IllegalArgumentException("there is nothing to take " + field + " from: the table or the list is empty");
        return items.stream().map(item -> encoded(Items.requireKey(item, field))).collect(Collectors.joining(","));
    }

    private static String encoded(String part)
    {
        return URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
