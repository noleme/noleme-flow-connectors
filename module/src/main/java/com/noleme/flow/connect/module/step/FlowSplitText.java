package com.noleme.flow.connect.module.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;

import java.util.Collection;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Splits a text into a list, at a separator and at line ends. Empty parts are dropped.
 */
public record FlowSplitText(@JsonPropertyDescription("The text between two items") @JsonProperty(defaultValue = ",") String separator) implements Transformer<String, Collection<String>>
{
    public FlowSplitText
    {
        if (separator.isEmpty())
            throw new IllegalArgumentException("its separator is empty");
    }

    @Override
    public Collection<String> transform(String text)
    {
        return text.lines()
            .flatMap(line -> Stream.of(line.split(Pattern.quote(this.separator))))
            .map(String::strip)
            .filter(item -> !item.isEmpty())
            .toList()
        ;
    }
}
