package com.noleme.flow.connect.module.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.BiTransformer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Groups two values into one, each under a name.
 */
public record FlowPairValues<I, J>(
    @JsonPropertyDescription("The name of the first value, such as `order`") @JsonProperty(defaultValue = "value") String value,
    @JsonPropertyDescription("The name of the second value") @JsonProperty(defaultValue = "other") String other
) implements BiTransformer<I, J, Map<String, Object>>
{
    public FlowPairValues
    {
        if (value.equals(other))
            throw new IllegalArgumentException("two values can't both be named " + value);
    }

    @Override
    public Map<String, Object> transform(I one, J another)
    {
        var both = new LinkedHashMap<String, Object>();
        both.put(this.value, one);
        both.put(this.other, another);
        return both;
    }
}
