package com.noleme.flow.playground.engine.look;

import com.noleme.flow.playground.TestProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LookTest
{
    private HttpServer server;

    private static final LookProperties PROPERTIES = TestProperties.of(LookProperties.class);
    private static final String TOWNS = "town;people\nBesançon;119249\nNîmes;148104\n";

    @BeforeEach
    void start() throws IOException
    {
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        this.server.start();
    }

    @AfterEach
    void stop()
    {
        this.server.stop(0);
    }

    @Test
    void showsATextAsItIs() throws Exception
    {
        var seen = this.look(TOWNS.getBytes(StandardCharsets.UTF_8));
        assertEquals(TOWNS, seen.start());
        assertTrue(seen.isWhole());
        assertEquals(OptionalLong.of(3), seen.lines());
        assertEquals(Optional.of("UTF-8"), seen.encoding());
        assertEquals(Optional.of("UTF-8, with a byte order mark"), this.look(("\uFEFF" + TOWNS).getBytes(StandardCharsets.UTF_8)).encoding());

        var old = this.look(TOWNS.getBytes(Charset.forName("windows-1252")));
        assertEquals(TOWNS, old.start());
        assertTrue(old.encoding().orElseThrow().startsWith("windows-1252"));
    }

    @Test
    void looksInsideWhatIsPacked() throws Exception
    {
        var gzip = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(gzip)) {
            out.write(TOWNS.getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(TOWNS, this.look(gzip.toByteArray()).start());

        var zip = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(zip)) {
            for (var name : List.of("data/", "data/towns.csv", "data/readme.txt"))
            {
                out.putNextEntry(new ZipEntry(name));
                if (name.endsWith("csv"))
                    out.write(TOWNS.getBytes(StandardCharsets.UTF_8));
            }
        }
        var seen = this.look(zip.toByteArray());
        assertEquals(List.of("data/", "data/towns.csv", "data/readme.txt"), seen.inside());
        assertEquals(TOWNS, seen.start());
    }

    /* A file of the web can be larger than what fits in memory */
    @Test
    void readsOnlyTheStartOfWhatIsLarge() throws Exception
    {
        var random = new Random(7);
        var rows = IntStream.range(0, 1_500_000).mapToObj(i -> i + ";" + random.nextInt()).collect(Collectors.joining("\n")).getBytes(StandardCharsets.UTF_8);
        var gzip = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(gzip)) {
            out.write(rows);
        }
        assertTrue(gzip.size() > 8_000_000, "it is cut before it is unpacked");
        for (var large : List.of(rows, gzip.toByteArray()))
        {
            var seen = this.look(large);
            assertTrue(seen.start().startsWith("0;"));
            assertEquals(12_000, seen.start().length());
            assertFalse(seen.isWhole());
            assertEquals(OptionalLong.empty(), seen.lines());
            assertEquals(OptionalLong.of(large.length), seen.bytes());
        }
    }

    @Test
    void showsAFewItemsOfTheListsOfAJson() throws Exception
    {
        var line = IntStream.range(0, 5_000).mapToObj(i -> "[" + i + ",48.8]").collect(Collectors.joining(","));
        var seen = this.look(("{\"features\":[{\"geometry\":[" + line + "],\"name\":\"Paris\"}]}").getBytes(StandardCharsets.UTF_8));
        assertTrue(seen.start().contains("… and 4997 more") && seen.start().contains("\"Paris\""), seen.start());
        assertFalse(seen.isWhole());

        var lines = "{\"a\":1}\n".repeat(3_000);
        assertEquals(lines.substring(0, 12_000), this.look(lines.getBytes(StandardCharsets.UTF_8)).start());
    }

    @Test
    void tellsWhatIsNoText() throws Exception
    {
        var seen = this.look(new byte[]{'P', 'A', 'R', '1', 0, 0, 7});
        assertEquals(Optional.empty(), seen.encoding());
        assertEquals("", seen.start());
    }

    @Test
    void staysOnTheWeb() throws Exception
    {
        var look = new Look(PROPERTIES, Look::isPublic);
        for (var address : List.of("http://localhost:" + this.server.getAddress().getPort(), "http://127.0.0.1/", "http://10.1.2.3/", "http://192.168.0.1/", "http://169.254.169.254/latest", "http://100.64.0.1/", "http://0.0.0.0/", "http://[::1]/", "http://[fd00::1]/", "http://[::ffff:127.0.0.1]/"))
            assertTrue(assertThrows(IOException.class, () -> look.at(URI.create(address)), address).getMessage().endsWith("on the server or its network"), address);
        for (var address : List.of("file:///etc/hosts", "data.csv", "//example.com/data.csv", "ftp://example.com/data.csv"))
            assertTrue(assertThrows(IOException.class, () -> look.at(URI.create(address)), address).getMessage().contains("isn't an address of the web"), address);
        assertTrue(Look.isPublic(InetAddress.getByName("93.184.215.14")) && Look.isPublic(InetAddress.getByName("2606:2800:21f:cb07:6820:80da:af6b:8b2c")));
    }

    /* An address of the web could lead to one of this network */
    @Test
    void looksAtWhereARedirectionLeads() throws Exception
    {
        this.server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Location", exchange.getRequestURI().getPath().equals("/twice") ? "/once" : "http://127.0.0.2/");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        var home = InetAddress.getByName("127.0.0.1");
        var refused = assertThrows(IOException.class, () -> new Look(PROPERTIES, home::equals).at(this.address().resolve("/twice")));
        assertTrue(refused.getMessage().startsWith("127.0.0.2 isn't on the web"), refused.getMessage());
    }

    private Look.Seen look(byte[] content) throws Exception
    {
        try {
            this.server.removeContext("/");
        }
        catch (IllegalArgumentException _) {
            /* The first one */
        }
        this.server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, content.length);
            try (var body = exchange.getResponseBody()) {
                body.write(content);
            }
            catch (IOException _) {
                /* It stops reading what is large */
            }
        });
        return new Look(PROPERTIES, _ -> true).at(this.address());
    }

    private URI address()
    {
        return URI.create("http://127.0.0.1:" + this.server.getAddress().getPort() + "/");
    }
}
