package com.noleme.flow.connect.commons.step;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.extractor.Extractor;
import com.noleme.flow.connect.commons.HttpSession;

import java.io.InputStream;

/**
 * Asks for an address, and opens the answer.
 */
public record HttpGet(
    HttpSession api,
    @JsonPropertyDescription("A path under the connection's base address, such as `rates`, or a full address if it has none") String path
) implements Extractor<InputStream>
{
    @Override
    public InputStream extract() throws Exception
    {
        return this.api.open(this.path);
    }
}
