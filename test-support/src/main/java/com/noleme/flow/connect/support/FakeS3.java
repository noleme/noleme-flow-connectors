package com.noleme.flow.connect.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * An S3 in memory, over HTTP: what the client really sends is what is tested. It lists {@value #PAGE} objects at a time, and
 * fails on demand.
 */
public final class FakeS3 implements AutoCloseable
{
    /* By bucket, then by key */
    private final Map<String, NavigableMap<String, byte[]>> buckets = new ConcurrentHashMap<>();
    private final Map<String, Map<Integer, byte[]>> uploads = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Set<Integer> connections = ConcurrentHashMap.newKeySet();
    private final AtomicInteger uploadIds = new AtomicInteger();
    private final AtomicInteger droppedByClient = new AtomicInteger();
    private final HttpServer server;
    private volatile Failure failure = new Failure(Fault.REFUSED, _ -> false);
    /* Called with each request, before it is answered */
    private volatile Consumer<Request> watcher = _ -> {};

    public static final int PAGE = 10;
    private static final int SMALLEST_PART = 5 * 1024 * 1024;
    private static final Pattern PART = Pattern.compile("<ETag>(?:&quot;|\")(-?\\d+)(?:&quot;|\")</ETag>\\s*<PartNumber>(\\d+)</PartNumber>|<PartNumber>(\\d+)</PartNumber>\\s*<ETag>(?:&quot;|\")(-?\\d+)(?:&quot;|\")</ETag>");

    public record Request(String method, String bucket, String key, Map<String, String> query, Map<String, String> headers)
    {
        public boolean isPart(int number)
        {
            return ("" + number).equals(this.query.get("partNumber"));
        }
    }

    public enum Fault
    {
        REFUSED(400),
        FORBIDDEN(403),
        CONFLICT(409),
        /* The client tries again after this one */
        UNAVAILABLE(503),
        /* An object whose connection drops halfway */
        CUT(200),
        /* An object that isn't what its checksum tells */
        CORRUPT(200),
        /* A copy, or the end of an upload, that fails once S3 has started to answer: the error is in what looks like a success */
        LATE(200),
        ;

        private final int status;

        Fault(int status)
        {
            this.status = status;
        }
    }

    private record Failure(Fault fault, Predicate<Request> requests) {}

    public FakeS3() throws IOException
    {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        this.server.createContext("/", exchange -> {
            try (exchange) {
                this.answer(exchange);
            }
        });
        this.server.start();
    }

    public URI endpoint()
    {
        return URI.create("http://127.0.0.1:" + this.server.getAddress().getPort());
    }

    /**
     * The client's own defaults, apart from where it connects.
     */
    public S3ClientBuilder builder()
    {
        return this.signing(S3Client.builder().endpointOverride(this.endpoint()).forcePathStyle(true));
    }

    public S3ClientBuilder signing(S3ClientBuilder builder)
    {
        return builder
            .region(Region.US_EAST_1)
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("key", "secret")))
        ;
    }

    public NavigableMap<String, byte[]> bucket(String name)
    {
        return this.buckets.computeIfAbsent(name, _ -> new ConcurrentSkipListMap<>());
    }

    public String text(String bucket, String key)
    {
        return new String(this.bucket(bucket).get(key), StandardCharsets.UTF_8);
    }

    public List<Request> requests(Predicate<Request> which)
    {
        return this.requests.stream().filter(which).toList();
    }

    /**
     * How many uploads were neither completed nor aborted.
     */
    public int openUploads()
    {
        return this.uploads.size();
    }

    /**
     * How many connections the requests came from.
     */
    public int connections()
    {
        return this.connections.size();
    }

    /**
     * How many objects the client stopped reading before their end.
     */
    public int droppedByClient()
    {
        return this.droppedByClient.get();
    }

    public void fail(Fault fault, Predicate<Request> requests)
    {
        this.failure = new Failure(fault, requests);
    }

    public void recover()
    {
        this.fail(Fault.REFUSED, _ -> false);
    }

    public void watch(Consumer<Request> watcher)
    {
        this.watcher = watcher;
    }

    @Override
    public void close()
    {
        this.server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException
    {
        this.connections.add(exchange.getRemoteAddress().getPort());
        var path = exchange.getRequestURI().getPath().substring(1).split("/", 2);
        var headers = new HashMap<String, String>();
        exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(), values.getFirst()));
        var request = new Request(exchange.getRequestMethod(), path[0], path.length > 1 ? path[1] : "", query(exchange.getRequestURI().getRawQuery()), headers);
        this.requests.add(request);
        this.watcher.accept(request);
        var body = content(headers, exchange.getRequestBody().readAllBytes());

        var failure = this.failure;
        boolean fails = failure.requests().test(request);
        if (fails && failure.fault().status != 200)
        {
            error(exchange, failure.fault().status, failure.fault().name());
            return;
        }
        var bucket = this.bucket(request.bucket());
        var key = request.key();
        var upload = request.query().get("uploadId");
        if (fails && failure.fault() == Fault.LATE)
        {
            respond(exchange, "<Error><Code>LATE</Code><Message>LATE</Message></Error>");
            return;
        }
        switch (request.method())
        {
            case "GET" -> {
                if (key.isEmpty())
                    respond(exchange, this.list(request));
                else if (bucket.containsKey(key))
                    this.give(exchange, request, bucket.get(key), fails ? failure.fault() : null);
                else
                    error(exchange, 404, "NoSuchKey");
            }
            case "HEAD" -> {
                if (bucket.containsKey(key))
                    exchange.getResponseHeaders().add("Content-Length", "" + bucket.get(key).length);
                exchange.sendResponseHeaders(bucket.containsKey(key) ? 200 : 404, -1);
            }
            case "DELETE" -> {
                if (upload != null)
                    this.uploads.remove(upload);
                else
                    bucket.remove(key);
                exchange.sendResponseHeaders(204, -1);
            }
            case "PUT" -> {
                if (upload != null)
                {
                    this.uploads.get(upload).put(Integer.parseInt(request.query().get("partNumber")), body);
                    exchange.getResponseHeaders().add("ETag", "\"" + Arrays.hashCode(body) + "\"");
                    exchange.sendResponseHeaders(200, -1);
                }
                else if (headers.containsKey("x-amz-copy-source"))
                    this.copy(exchange, request);
                else if (headers.containsKey("if-none-match") && bucket.putIfAbsent(key, body) != null)
                    error(exchange, 412, "PreconditionFailed");
                else
                {
                    bucket.put(key, body);
                    exchange.sendResponseHeaders(200, -1);
                }
            }
            case "POST" -> {
                if (request.query().containsKey("uploads"))
                {
                    var id = "upload-" + this.uploadIds.incrementAndGet();
                    this.uploads.put(id, new ConcurrentSkipListMap<>());
                    respond(exchange, "<InitiateMultipartUploadResult><UploadId>" + id + "</UploadId></InitiateMultipartUploadResult>");
                }
                else
                    this.complete(exchange, request, new String(body));
            }
            default -> error(exchange, 405, "MethodNotAllowed");
        }
    }

    private void give(HttpExchange exchange, Request request, byte[] object, Fault fault) throws IOException
    {
        /* The client asks for a checksum after the content, unless it is told not to */
        var checksum = new byte[0];
        if ("append-md5".equals(request.headers().get("x-amz-te")))
        {
            exchange.getResponseHeaders().add("x-amz-transfer-encoding", "append-md5");
            checksum = md5(object);
        }
        if (fault == Fault.CORRUPT)
            checksum[0]++;
        int size = object.length + checksum.length;
        exchange.sendResponseHeaders(200, size == 0 ? -1 : size);
        try {
            exchange.getResponseBody().write(object, 0, fault == Fault.CUT ? object.length / 2 : object.length);
            if (fault != Fault.CUT)
                exchange.getResponseBody().write(checksum);
            exchange.getResponseBody().flush();
        }
        catch (IOException e) {
            this.droppedByClient.incrementAndGet();
            throw e;
        }
    }

    private void copy(HttpExchange exchange, Request request) throws IOException
    {
        var source = URLDecoder.decode(request.headers().get("x-amz-copy-source"), StandardCharsets.UTF_8).replaceFirst("^/", "").split("/", 2);
        var copied = this.bucket(source[0]).get(source[1]);
        if (copied == null)
        {
            error(exchange, 404, "NoSuchKey");
            return;
        }
        this.bucket(request.bucket()).put(request.key(), copied);
        respond(exchange, "<CopyObjectResult><ETag>\"copy\"</ETag></CopyObjectResult>");
    }

    /* As S3 does, it only takes the parts that it was sent, in order, and none too small but the last */
    private void complete(HttpExchange exchange, Request request, String listed) throws IOException
    {
        var sent = this.uploads.get(request.query().get("uploadId"));
        var parts = PART.matcher(listed).results().toList();
        var whole = new ByteArrayOutputStream();
        int previous = 0;
        for (var part : parts)
        {
            int number = Integer.parseInt(part.group(2) != null ? part.group(2) : part.group(3));
            var tag = part.group(1) != null ? part.group(1) : part.group(4);
            var content = sent.get(number);
            if (content == null || number <= previous || !tag.equals("" + Arrays.hashCode(content)) || (part != parts.getLast() && content.length < SMALLEST_PART))
            {
                error(exchange, 400, "InvalidPart");
                return;
            }
            whole.write(content);
            previous = number;
        }
        if (parts.isEmpty())
        {
            error(exchange, 400, "MalformedXML");
            return;
        }
        this.uploads.remove(request.query().get("uploadId"));
        this.bucket(request.bucket()).put(request.key(), whole.toByteArray());
        respond(exchange, "<CompleteMultipartUploadResult><ETag>\"whole\"</ETag></CompleteMultipartUploadResult>");
    }

    private String list(Request request)
    {
        var from = request.query().getOrDefault("continuation-token", "");
        var found = this.bucket(request.bucket()).tailMap(from, false).entrySet().stream()
            .filter(object -> object.getKey().startsWith(request.query().getOrDefault("prefix", "")))
            .limit(PAGE + 1)
            .toList()
        ;
        var page = found.stream().limit(PAGE).toList();
        boolean more = found.size() > PAGE;
        boolean encoded = "url".equals(request.query().get("encoding-type"));
        return "<ListBucketResult><IsTruncated>" + more + "</IsTruncated>"
            + (encoded ? "<EncodingType>url</EncodingType>" : "")
            + (more ? "<NextContinuationToken>" + xml(page.getLast().getKey()) + "</NextContinuationToken>" : "")
            + page.stream()
                .map(object -> "<Contents><Key>" + (encoded ? URLEncoder.encode(object.getKey(), StandardCharsets.UTF_8) : xml(object.getKey())) + "</Key><Size>" + object.getValue().length + "</Size><LastModified>2026-12-23T00:00:00.000Z</LastModified></Contents>")
                .collect(Collectors.joining())
            + "</ListBucketResult>"
        ;
    }

    private static byte[] md5(byte[] content)
    {
        try {
            return MessageDigest.getInstance("MD5").digest(content);
        }
        catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String xml(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;");
    }

    private static Map<String, String> query(String raw)
    {
        if (raw == null)
            return Map.of();
        return Arrays.stream(raw.split("&"))
            .map(pair -> pair.split("=", 2))
            .collect(Collectors.toMap(pair -> pair[0], pair -> pair.length > 1 ? URLDecoder.decode(pair[1], StandardCharsets.UTF_8) : ""))
        ;
    }

    /* The client sends most of its uploads in chunks, each with its size in hexadecimal, and possibly headers at the end */
    private static byte[] content(Map<String, String> headers, byte[] body) throws IOException
    {
        if (!headers.getOrDefault("x-amz-content-sha256", "").startsWith("STREAMING"))
            return body;
        var in = new ByteArrayInputStream(body);
        var out = new ByteArrayOutputStream();
        for (int size = size(in); size > 0; size = size(in))
        {
            out.write(in.readNBytes(size));
            in.readNBytes(2);
        }
        return out.toByteArray();
    }

    private static int size(InputStream in) throws IOException
    {
        var line = new StringBuilder();
        for (int read = in.read(); read != '\n'; read = in.read())
            line.append((char) read);
        return Integer.parseInt(line.toString().trim().split(";")[0], 16);
    }

    private static void error(HttpExchange exchange, int status, String code) throws IOException
    {
        var body = ("<Error><Code>" + code + "</Code><Message>" + code + "</Message></Error>").getBytes();
        boolean head = exchange.getRequestMethod().equals("HEAD");
        exchange.sendResponseHeaders(status, head ? -1 : body.length);
        if (!head)
            exchange.getResponseBody().write(body);
    }

    private static void respond(HttpExchange exchange, String xml) throws IOException
    {
        var body = xml.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
    }
}
