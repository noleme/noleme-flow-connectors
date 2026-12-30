package com.noleme.flow.connect.commons.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.internal.EndAtTimeout;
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
    @JsonPropertyDescription("What to do if the time limit of the connection comes while the answer is being read. `FAIL` stops the run. `END` takes the answer as over, for one that never ends: the run goes on with what came until then") @JsonProperty(defaultValue = "FAIL") OnTimeout onTimeout,
    @InputsOf("path") Map<String, Object> inputs
) implements Extractor<InputStream> {
    public HttpGet(HttpSession api, String path)
    {
        this(api, path, OnTimeout.FAIL);
    }

    public HttpGet(HttpSession api, String path, OnTimeout onTimeout)
    {
        this(api, path, onTimeout, Map.of());
    }

    public HttpGet(HttpSession api, String path, Map<String, Object> inputs)
    {
        this(api, path, OnTimeout.FAIL, inputs);
    }

    public HttpGet
    {
        path = Filled.withInputs(path, inputs);
    }

    @Override
    public InputStream extract() throws Exception
    {
        var answer = this.api.open(this.path);
        return this.onTimeout == OnTimeout.END ? new EndAtTimeout(answer) : answer;
    }

    public enum OnTimeout { FAIL, END }
}
