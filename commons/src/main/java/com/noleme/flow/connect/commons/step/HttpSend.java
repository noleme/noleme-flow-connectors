package com.noleme.flow.connect.commons.step;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.actor.transformer.Transformer;
import com.noleme.flow.connect.commons.HttpApi.Header;
import com.noleme.flow.connect.commons.HttpSession;
import com.noleme.flow.connect.commons.internal.Filled;
import com.noleme.flow.connect.module.item.Items;
import com.noleme.flow.connect.module.settings.InputsOf;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Sends a value to a server, and opens the answer.
 */
public record HttpSend<I>(
    HttpSession api,
    @JsonPropertyDescription("Where to send it, under the address of the connection. By default, that address itself, as for a webhook. `{}` is replaced with the value, and `{name}` with one of its fields, as in `orders/{id}`") Optional<String> path,
    @JsonPropertyDescription("What the server is asked to do. Most APIs create with `POST`, replace with `PUT`, change with `PATCH` and remove with `DELETE`") @JsonProperty(defaultValue = "POST") Method method,
    @JsonPropertyDescription("What is sent: the value as `JSON`, its fields as those of a `FORM`, or `NOTHING` but the address. Texts and bytes are sent as they are. By default, `JSON`, and `NOTHING` with `DELETE`") Optional<Body> body,
    @JsonPropertyDescription("The type of what is sent, for a text or bytes that aren't JSON, such as `text/csv`. By default, that of `body`") Optional<String> contentType,
    @JsonPropertyDescription("Other headers, such as an `Idempotency-Key` that keeps a second attempt from creating twice. `{name}` in a value is replaced with a field of what is sent. They aren't for passwords, which go in the connection") Optional<List<Header>> headers,
    @InputsOf("path") Map<String, Object> inputs
) implements Transformer<I, InputStream> {
    public HttpSend(HttpSession api, Optional<String> path, Method method, Optional<Body> body, Optional<String> contentType, Optional<List<Header>> headers)
    {
        this(api, path, method, body, contentType, headers, Map.of());
    }

    public HttpSend
    {
        path = path.map(written -> Filled.withInputs(written, inputs));
    }

    @Override
    public InputStream transform(I value) throws Exception
    {
        var body = this.body.orElse(this.method == Method.DELETE ? Body.NOTHING : Body.JSON);
        var headers = new LinkedHashMap<String, String>();
        if (body != Body.NOTHING)
            headers.put("Content-Type", this.contentType.orElse(body == Body.FORM ? "application/x-www-form-urlencoded" : "application/json"));
        this.headers.orElse(List.of()).forEach(header -> headers.put(header.name(), new Filled(header.value()).asText(value)));
        return this.api.send(this.method.name(), this.path.map(written -> new Filled(written).asPath(value)).orElse(""), headers, bytes(body, value));
    }

    private static byte[] bytes(Body body, Object value)
    {
        /* What was read for a first attempt isn't there for a second one, which would send nothing */
        if (body != Body.NOTHING && value instanceof InputStream)
            throw new IllegalArgumentException("a content that is open can't be sent: read it first, for example with commons.parse-json");
        return switch (body) {
            case NOTHING -> new byte[0];
            case FORM -> form(value).getBytes(StandardCharsets.UTF_8);
            case JSON -> Items.bytes(value);
        };
    }

    /** A field that is empty is left out. */
    private static String form(Object value)
    {
        if (value instanceof String text)
            return text;
        return Items.fields(value).properties().stream()
            .filter(field -> !field.getValue().isNull())
            .map(field -> Filled.encoded(field.getKey()) + "=" + Filled.encoded(field.getValue().isValueNode() ? field.getValue().asString() : field.getValue().toString()))
            .collect(Collectors.joining("&"))
        ;
    }

    public enum Method { POST, PUT, PATCH, DELETE }
    public enum Body { JSON, FORM, NOTHING }
}
