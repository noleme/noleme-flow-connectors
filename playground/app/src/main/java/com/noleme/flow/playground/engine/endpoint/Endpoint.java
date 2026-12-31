package com.noleme.flow.playground.engine.endpoint;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Makes a flow an API: each call runs it, as it was last saved, and is answered with one of its results.
 *
 * @param verb the only one that it's called with
 * @param result the name of the one that is sent back
 * @param asked the keys of the inputs that a call can give
 * @param inputs as someone types them: the values of the others, and those of an input that a call leaves out. The rest takes its default
 * @param cacheSeconds how long an answer is sent again to the calls that give the same inputs. Empty if each call runs the flow
 * @param isOn false if someone holds it
 * @param since when it was set as it is
 */
public record Endpoint(String flow, Verb verb, String result, Format format, Set<String> asked, Map<String, String> inputs, Optional<Integer> cacheSeconds, boolean isOn, Instant since)
{
    /** A day. */
    static final int MAX_CACHE_SECONDS = 86_400;

    public Endpoint
    {
        asked = Set.copyOf(asked);
        inputs = Map.copyOf(inputs);
    }

    /** {@code TEXT} sends a text without the quotes that it has in JSON. */
    public enum Format { JSON, TEXT }

    public enum Verb
    {
        GET, POST, PUT, PATCH, DELETE;

        /** Whether the inputs of a call are in its address, and not in its body. */
        public boolean isInAddress()
        {
            return switch (this) {
                case GET, DELETE -> true;
                case POST, PUT, PATCH -> false;
            };
        }
    }
}
