package com.noleme.flow.playground.sample.demo;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.RestHeader;
import org.jboss.resteasy.reactive.RestQuery;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The files of the shop, as an S3 client asks for them: enough of the protocol for the steps of the module s3. A bucket is there as soon as
 * it has a file.
 * <p>
 * shortcut: a file goes in one request, of {@value ShopStore#LARGEST} bytes at most. The client sends what is over 16 MB in parts, which this doesn't take.
 */
@OnlyWithDemo
@Path("demo/store/{bucket}")
public class ShopStoreResource
{
    private final ShopStore store;

    ShopStoreResource(ShopStore store)
    {
        this.store = store;
    }

    @GET
    @Produces(MediaType.APPLICATION_XML)
    public String list(String bucket, @RestQuery @DefaultValue("") String prefix)
    {
        return "<ListBucketResult><IsTruncated>false</IsTruncated>"
            + this.store.under(bucket, prefix).stream()
                .map(file -> "<Contents><Key>" + Html.escaped(file.key()) + "</Key><Size>" + file.content().length + "</Size><LastModified>" + file.at() + "</LastModified></Contents>")
                .collect(Collectors.joining())
            + "</ListBucketResult>"
        ;
    }

    /** A browser saves it, whatever it is: shown, a page that someone put there would be one of the playground. */
    @GET
    @Path("{key:.+}")
    public Response read(String bucket, String key)
    {
        return this.store.find(bucket, key)
            .map(file -> Response.ok(file.content(), MediaType.APPLICATION_OCTET_STREAM).header("Content-Disposition", "attachment").header("X-Content-Type-Options", "nosniff").build())
            .orElseGet(() -> refused(404, "NoSuchKey"))
        ;
    }

    @PUT
    @Path("{key:.+}")
    public Response write(String bucket, String key, byte[] content, @RestHeader("If-None-Match") Optional<String> ifNoneMatch, @RestHeader("x-amz-copy-source") Optional<String> source)
    {
        if (source.isPresent())
            return this.copy(URLDecoder.decode(source.get(), StandardCharsets.UTF_8), bucket, key);
        var file = content == null ? new byte[0] : content;
        if (file.length > ShopStore.LARGEST)
            return refused(400, "EntityTooLarge");
        if (ifNoneMatch.isPresent() && !this.store.putIfAbsent(bucket, key, file))
            return refused(412, "PreconditionFailed");
        if (ifNoneMatch.isEmpty())
            this.store.put(bucket, key, file);
        return Response.ok().build();
    }

    @DELETE
    @Path("{key:.+}")
    public void delete(String bucket, String key)
    {
        this.store.remove(bucket, key);
    }

    private Response copy(String source, String bucket, String key)
    {
        var from = source.replaceFirst("^/", "").split("/", 2);
        return this.store.find(from[0], from.length > 1 ? from[1] : "")
            .map(file -> {
                this.store.put(bucket, key, file.content());
                return Response.ok("<CopyObjectResult/>", MediaType.APPLICATION_XML).build();
            })
            .orElseGet(() -> refused(404, "NoSuchKey"))
        ;
    }

    private static Response refused(int status, String code)
    {
        return Response.status(status).entity("<Error><Code>" + code + "</Code><Message>" + code + "</Message></Error>").type(MediaType.APPLICATION_XML).build();
    }
}
