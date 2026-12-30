package com.noleme.flow.playground.engine.look;

import com.noleme.flow.connect.module.definition.Formats;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipInputStream;

/**
 * Shows what is at an address of the web, for who has to write a flow that reads it: its first characters as they are, since what sums
 * up a page loses what matters in data.
 */
public final class Look
{
    private final LookProperties properties;
    private final Predicate<InetAddress> isAllowed;
    private final HttpClient client;

    private static final Charset OLD = Charset.forName("windows-1252");
    private static final int REDIRECTIONS = 5;
    /* JSON shows its shape: a few items of each list, and the start of each text */
    private static final int ITEMS = 3;
    private static final int TEXT = 300;

    /** @param isAllowed the machines that it can ask */
    public Look(LookProperties properties, Predicate<InetAddress> isAllowed)
    {
        this.properties = properties;
        this.isAllowed = isAllowed;
        this.client = HttpClient.newBuilder().followRedirects(Redirect.NEVER).connectTimeout(properties.timeout()).build();
    }

    /** Neither this machine nor its network: who asks may do it for a page that they read. */
    public static boolean isPublic(InetAddress address)
    {
        int first = address.getAddress()[0] & 0xff, second = address.getAddress()[1] & 0xff;
        boolean isIPv6 = address.getAddress().length > 4;
        /* The private addresses of IPv6, and those that a provider shares */
        boolean isShared = isIPv6 ? (first & 0xfe) == 0xfc : first == 0 || first == 100 && (second & 0xc0) == 64;
        return !(address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress() || isShared);
    }

    /** @throws IOException if it can't be read, or isn't on the web */
    public Seen at(URI address) throws IOException, InterruptedException
    {
        var response = this.ask(address);
        try (var body = response.body()) {
            var read = this.first(body, true);
            var inside = new ArrayList<String>();
            var part = this.unpacked(read, inside);
            var type = response.headers().firstValue("Content-Type").orElse("");
            var size = response.headers().firstValueAsLong("Content-Length");
            if (!isText(part.bytes()))
                return new Seen(response.uri(), response.statusCode(), type, size, inside, Optional.empty(), OptionalLong.empty(), "", false);

            var decoded = decoded(part.bytes());
            var shown = part.isWhole() ? this.shortened(decoded.text()) : decoded.text();
            return new Seen(
                response.uri(), response.statusCode(), type, size, inside, Optional.of(decoded.encoding()),
                part.isWhole() ? OptionalLong.of(decoded.text().lines().count()) : OptionalLong.empty(),
                shown.substring(0, Math.min(shown.length(), this.properties.maxCharacters())),
                part.isWhole() && shown.equals(decoded.text()) && shown.length() <= this.properties.maxCharacters()
            );
        }
    }

    /** Each address that it leads to is looked at first. */
    private HttpResponse<InputStream> ask(URI address) throws IOException, InterruptedException
    {
        for (int i = 0; i <= REDIRECTIONS; i++)
        {
            this.check(address);
            var response = this.client.send(HttpRequest.newBuilder(address).timeout(this.properties.timeout()).header("User-Agent", "noleme-flow").build(), BodyHandlers.ofInputStream());
            var next = response.headers().firstValue("Location");
            if (response.statusCode() / 100 != 3 || next.isEmpty())
                return response;
            response.body().close();
            address = address.resolve(next.get().replace(" ", "%20"));
        }
        throw new IOException("It redirects more than " + REDIRECTIONS + " times");
    }

    private void check(URI address) throws IOException
    {
        if (address.getHost() == null || !List.of("http", "https").contains(String.valueOf(address.getScheme()).toLowerCase(Locale.ROOT)))
            throw new IOException(address + " isn't an address of the web, such as https://example.com/data.csv");
        if (!Arrays.stream(InetAddress.getAllByName(address.getHost())).allMatch(this.isAllowed))
            throw new IOException(address.getHost() + " isn't on the web, but on the server or its network");
    }

    /** @param isStrict false for what was cut: its end can't be unpacked */
    private Part first(InputStream from, boolean isStrict) throws IOException
    {
        var read = new ByteArrayOutputStream();
        try {
            var some = new byte[1 << 16];
            for (int n; read.size() <= this.properties.maxBytes() && (n = from.read(some)) >= 0; )
                read.write(some, 0, n);
        }
        catch (EOFException e) {
            if (isStrict)
                throw e;
            return new Part(read.toByteArray(), false);
        }
        return read.size() > this.properties.maxBytes() ? new Part(Arrays.copyOf(read.toByteArray(), this.properties.maxBytes()), false) : new Part(read.toByteArray(), true);
    }

    private Part unpacked(Part read, List<String> inside) throws IOException
    {
        var bytes = new ByteArrayInputStream(read.bytes());
        if (startsWith(read.bytes(), 0x1f, 0x8b))
            return this.first(new GZIPInputStream(bytes), read.isWhole());
        if (!startsWith(read.bytes(), 'P', 'K', 3, 4))
            return read;

        inside.addAll(namesIn(read));
        if (inside.stream().allMatch(name -> name.endsWith("/")))
            return new Part(new byte[0], read.isWhole());
        var zip = new ZipInputStream(bytes);
        while (zip.getNextEntry().isDirectory())
            continue;
        return this.first(zip, read.isWhole());
    }

    private static List<String> namesIn(Part read) throws IOException
    {
        var names = new ArrayList<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(read.bytes()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
                names.add(entry.getName());
        }
        catch (EOFException e) {
            /* Those that come after what was read are missing */
            if (read.isWhole())
                throw e;
        }
        return names;
    }

    private static boolean startsWith(byte[] bytes, int... signature)
    {
        for (int i = 0; i < signature.length; i++)
            if (bytes.length <= i || bytes[i] != (byte) signature[i])
                return false;
        return true;
    }

    private static boolean isText(byte[] bytes)
    {
        for (int i = 0; i < Math.min(bytes.length, 8_192); i++)
            if (bytes[i] == 0)
                return false;
        return true;
    }

    /** What isn't in UTF-8 is most often an export of an office suite. */
    private static Decoded decoded(byte[] bytes)
    {
        var text = CharBuffer.allocate(bytes.length);
        /* The last character can be cut */
        if (StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes), text, false).isError())
            return new Decoded(new String(bytes, OLD), OLD.name() + ", most likely: it isn't UTF-8");
        var read = text.flip().toString();
        return read.startsWith("\uFEFF") ? new Decoded(read.substring(1), "UTF-8, with a byte order mark") : new Decoded(read, "UTF-8");
    }

    /** JSON with a few items of each list, since the first one alone could be too long. Anything else as it is. */
    private String shortened(String text)
    {
        if (text.length() <= this.properties.maxCharacters() || !text.stripLeading().startsWith("{") && !text.stripLeading().startsWith("["))
            return text;
        try {
            return Formats.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(this.shortened(Formats.JSON.readTree(text)));
        }
        catch (JacksonException _) {
            /* Such as one value a line */
            return text;
        }
    }

    private JsonNode shortened(JsonNode value)
    {
        if (value.isString() && value.asString().length() > TEXT)
            return Formats.JSON.valueToTree(value.asString().substring(0, TEXT) + "…");
        if (value.isObject())
        {
            var some = Formats.JSON.createObjectNode();
            value.properties().forEach(property -> some.set(property.getKey(), this.shortened(property.getValue())));
            return some;
        }
        if (!value.isArray())
            return value;
        var some = Formats.JSON.createArrayNode();
        value.valueStream().limit(ITEMS).forEach(item -> some.add(this.shortened(item)));
        if (value.size() > ITEMS)
            some.add("… and " + (value.size() - ITEMS) + " more");
        return some;
    }

    /**
     * @param address where it really is
     * @param type what the server says it is
     * @param bytes its size as the server tells it
     * @param inside the names of the files of a zip, as many as could be read. Below is for the first one
     * @param encoding empty for what isn't text
     * @param lines how many there are, if all of it was read
     * @param start of a text, as it is. In JSON, the first items of each list
     * @param isWhole whether start is all of it
     */
    public record Seen(URI address, int status, String type, OptionalLong bytes, List<String> inside, Optional<String> encoding, OptionalLong lines, String start, boolean isWhole) {}

    /** @param isWhole false if there is more than what was read */
    private record Part(byte[] bytes, boolean isWhole) {}

    private record Decoded(String text, String encoding) {}
}
