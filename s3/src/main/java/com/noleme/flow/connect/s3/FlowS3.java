package com.noleme.flow.connect.s3;

import com.noleme.flow.actor.generator.Generator;
import com.noleme.flow.actor.generator.Next;
import com.noleme.flow.actor.loader.Loader;
import com.noleme.flow.actor.transformer.BiTransformer;
import com.noleme.flow.actor.transformer.Transformer;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Objects of Amazon S3, and of the stores that are compatible with it.
 * <p>
 * The client is given, and shared by the steps of a flow. What it refuses fails with an {@link IOException} that names the
 * object, and has the client's exception as its cause.
 */
public final class FlowS3
{
    private FlowS3() {}

    /**
     * Prepares a client for another store than Amazon's. The region and the credentials are left to set.
     * <p>
     * It asks for path-style requests, and for no more checksums than S3's API requires: the ones that the client adds to
     * every upload by default are refused by some stores.
     */
    public static S3ClientBuilder compatible(URI endpoint)
    {
        return S3Client.builder()
            .endpointOverride(endpoint)
            .forcePathStyle(true)
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
        ;
    }

    /**
     * Streams the objects whose keys start with that of a location, sorted by key, however many there are. That includes the
     * empty ones that some tools create for directories, whose keys end with a slash.
     */
    public static Transformer<S3Location, Generator<S3Entry>> list(S3Client client)
    {
        return prefix -> {
            /* Creating it asks for the first page */
            var objects = naming("list", prefix, () -> client.listObjectsV2Paginator(list -> list.bucket(prefix.bucket()).prefix(prefix.key())).contents().iterator());
            return () -> naming("list", prefix, () -> {
                if (!objects.hasNext())
                    return Next.end();
                var object = objects.next();
                return Next.item(new S3Entry(new S3Location(prefix.bucket(), object.key()), object.size(), object.lastModified()));
            });
        };
    }

    /**
     * Opens an object: {@code location.open(FlowS3.read(client))}.
     */
    public static Transformer<S3Location, InputStream> read(S3Client client)
    {
        return read(client, S3Properties.DEFAULT);
    }

    /** Same as {@link #read(S3Client)}, with properties of your own. */
    public static Transformer<S3Location, InputStream> read(S3Client client, S3Properties properties)
    {
        return at -> new ObjectStream(at, properties.worthReading(), naming("read", at, () -> client.getObject(
            get -> get.bucket(at.bucket()).key(at.key()),
            /* The client drops an object that isn't read within a minute, in case it was forgotten: a flow closes what it opens */
            ResponseTransformer.toInputStream(Duration.ZERO)
        )));
    }

    /**
     * Reads a small object: there is nothing to close, and the client starts again if the connection drops midway.
     */
    public static Transformer<S3Location, byte[]> readBytes(S3Client client)
    {
        return at -> naming("read", at, () -> client.getObjectAsBytes(get -> get.bucket(at.bucket()).key(at.key())).asByteArrayUnsafe());
    }

    /**
     * Writes bytes to the location they are joined with, and replaces the object that is there, if any.
     *
     * @return an actor that gives the location, for what comes next
     */
    public static BiTransformer<byte[], S3Location, S3Location> write(S3Client client)
    {
        return (content, at) -> naming("write", at, () -> {
            client.putObject(put -> put.bucket(at.bucket()).key(at.key()), body(content, content.length));
            return at;
        });
    }

    /**
     * Same as {@link #write}, except that an object that is already there is left as it is, even if several steps write it at
     * once.
     */
    public static BiTransformer<byte[], S3Location, S3Location> writeIfAbsent(S3Client client)
    {
        return writeIfAbsent(client, S3Properties.DEFAULT);
    }

    /** Same as {@link #writeIfAbsent(S3Client)}, with properties of your own. */
    public static BiTransformer<byte[], S3Location, S3Location> writeIfAbsent(S3Client client, S3Properties properties)
    {
        return (content, at) -> naming("write", at, () -> {
            for (int attempt = 1; ; attempt++)
            {
                try {
                    client.putObject(put -> put.bucket(at.bucket()).key(at.key()).ifNoneMatch("*"), body(content, content.length));
                    return at;
                }
                catch (S3Exception e) {
                    if (e.statusCode() == 412)
                        return at;
                    /* Another write was under way: there may be an object once it is over, or not */
                    if (e.statusCode() != 409 || attempt == properties.attempts())
                        throw e;
                }
            }
        });
    }

    /**
     * Same as {@link #write}, for an open stream of any size, which it reads to its end. From 16 MiB on, it is sent in parts,
     * each held in memory in turn; the object appears once they all are sent, and they are deleted if anything fails.
     */
    public static BiTransformer<InputStream, S3Location, S3Location> writeStream(S3Client client)
    {
        return writeStream(client, S3Properties.DEFAULT);
    }

    /** Same as {@link #writeStream(S3Client)}, with properties of your own, such as the size of the parts. */
    public static BiTransformer<InputStream, S3Location, S3Location> writeStream(S3Client client, S3Properties properties)
    {
        int partSize = properties.partSize();
        return (content, at) -> {
            /* Holds each part in turn */
            var part = content.readNBytes(partSize);
            if (part.length < partSize)
                return write(client).transform(part, at);

            var upload = naming("write", at, () -> client.createMultipartUpload(create -> create.bucket(at.bucket()).key(at.key())).uploadId());
            try {
                var parts = new ArrayList<CompletedPart>();
                for (int size = partSize; size > 0; size = content.readNBytes(part, 0, partSize))
                    parts.add(naming("write", at, sending(client, at, upload, parts.size() + 1, body(part, size))));
                return naming("write", at, () -> {
                    client.completeMultipartUpload(complete -> complete.bucket(at.bucket()).key(at.key()).uploadId(upload).multipartUpload(whole -> whole.parts(parts)));
                    return at;
                });
            }
            /* Errors as well, such as a lack of memory */
            catch (Throwable e) {
                abort(client, at, upload, e);
                throw e;
            }
        };
    }

    /**
     * Copies an object to the location it is joined with, without downloading it. S3 takes up to 5 GB at a time.
     *
     * @return an actor that gives the location of the copy
     */
    public static BiTransformer<S3Location, S3Location, S3Location> copy(S3Client client)
    {
        return (from, to) -> naming("copy to " + to + " from", from, () -> {
            client.copyObject(copy -> copy.sourceBucket(from.bucket()).sourceKey(from.key()).destinationBucket(to.bucket()).destinationKey(to.key()));
            return to;
        });
    }

    /**
     * Deletes an object. If there is none, nothing happens.
     */
    public static Loader<S3Location> delete(S3Client client)
    {
        return at -> naming("delete", at, () -> client.deleteObject(delete -> delete.bucket(at.bucket()).key(at.key())));
    }

    /**
     * Tells whether there is an object: {@code location.interruptIf(FlowS3.exists(client))}.
     */
    public static Transformer<S3Location, Boolean> exists(S3Client client)
    {
        return at -> {
            try {
                client.headObject(head -> head.bucket(at.bucket()).key(at.key()));
                return true;
            }
            catch (SdkException e) {
                if (e instanceof S3Exception refused && refused.statusCode() == 404)
                    return false;
                throw failure("look up", at, e);
            }
        };
    }

    private static Supplier<CompletedPart> sending(S3Client client, S3Location at, String upload, int number, RequestBody body)
    {
        return () -> {
            var tag = client.uploadPart(part -> part.bucket(at.bucket()).key(at.key()).uploadId(upload).partNumber(number), body).eTag();
            return CompletedPart.builder().partNumber(number).eTag(tag).build();
        };
    }

    private static void abort(S3Client client, S3Location at, String upload, Throwable failure)
    {
        /* The client sends nothing from an interrupted thread, and a run that fails interrupts the others */
        boolean interrupted = Thread.interrupted();
        try {
            client.abortMultipartUpload(abort -> abort.bucket(at.bucket()).key(at.key()).uploadId(upload));
        }
        catch (SdkException e) {
            failure.addSuppressed(e);
        }
        finally {
            if (interrupted)
                Thread.currentThread().interrupt();
        }
    }

    /* RequestBody.fromBytes makes a copy, and a part is large */
    private static RequestBody body(byte[] content, int size)
    {
        return RequestBody.fromContentProvider(() -> new ByteArrayInputStream(content, 0, size), size, "application/octet-stream");
    }

    /* The client's own messages don't tell the object */
    private static <T> T naming(String action, S3Location at, Supplier<T> request) throws IOException
    {
        try {
            return request.get();
        }
        catch (SdkException e) {
            throw failure(action, at, e);
        }
    }

    private static IOException failure(String action, S3Location at, Exception cause)
    {
        return new IOException("cannot " + action + " " + at + ": " + cause.getMessage(), cause);
    }

    /**
     * An open object, whose failures tell which one it is. The client's stream downloads what is left when it is closed: this
     * one drops the connection, unless only a little is left.
     */
    private static final class ObjectStream extends InputStream
    {
        private final S3Location at;
        private final int worthReading;
        private final ResponseInputStream<GetObjectResponse> object;
        private long left;

        ObjectStream(S3Location at, int worthReading, ResponseInputStream<GetObjectResponse> object)
        {
            this.at = at;
            this.worthReading = worthReading;
            this.object = object;
            /* Not every store tells it */
            this.left = Optional.ofNullable(object.response().contentLength()).orElse(Long.MAX_VALUE);
        }

        @Override
        public int read() throws IOException
        {
            var one = new byte[1];
            return this.read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException
        {
            try {
                int read = this.object.read(bytes, offset, length);
                this.left = read < 0 ? 0 : this.left - read;
                /* The client only verifies the whole once it is asked for what follows the last byte */
                if (read > 0 && this.left == 0)
                    this.object.read();
                return read;
            }
            catch (IOException | SdkException e) {
                throw failure("read", this.at, e);
            }
        }

        @Override
        public void close()
        {
            if (this.left > this.worthReading)
                this.object.abort();
            try {
                this.object.close();
            }
            /* Nobody asked for what is left */
            catch (IOException | SdkException _) {
            }
        }
    }
}
