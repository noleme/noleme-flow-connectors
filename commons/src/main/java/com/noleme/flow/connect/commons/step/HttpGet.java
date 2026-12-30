package com.noleme.flow.connect.commons.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.internal.Filled;
import com.noleme.flow.connect.module.settings.InputsOf;

import java.io.InputStream;
import java.util.Map;

/**
 * Asks for an address, and opens the answer.
 */
public record HttpGet(
    HttpSession api,
    @JsonPropertyDescription("A path under the connection's base address, such as `rates`, or a full address if it has none") String path,
    @InputsOf("path") Map<String, Object> inputs
) implements Extractor<InputStream> {
    public HttpGet(HttpSession api, String path)
    {
        this(api, path, Map.of());
    }

    public HttpGet
    {
        path = Filled.withInputs(path, inputs);
    }

    @Override
    public InputStream extract() throws Exception
    {
        return this.api.open(this.path);
    }
}
