package com.noleme.flow.connect.commons.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.internal.Filled;
import com.noleme.flow.connect.module.settings.InputsOf;

import java.io.InputStream;
import java.util.Map;

/**
 * Asks for an address that is made from a value, and opens the answer.
 */
public record HttpGetEach<I>(
    HttpSession api,
    @JsonPropertyDescription("The path to request. `{}` is replaced with the value, as in `products/{}`, and `{name}` with one of its fields, as in `map?x={place.x}`. For a table or a list, `{name}` becomes all its values, as in `12,15,18`, so watch the length of the address") @JsonProperty(defaultValue = "{}") String path,
    @InputsOf("path") Map<String, Object> inputs
) implements Transformer<I, InputStream>
{
    public HttpGetEach(HttpSession api, String path)
    {
        this(api, path, Map.of());
    }

    public HttpGetEach
    {
        path = Filled.withInputs(path, inputs);
    }

    @Override
    public InputStream transform(I value) throws Exception
    {
        return this.api.open(new Filled(this.path).asPath(value));
    }
}
