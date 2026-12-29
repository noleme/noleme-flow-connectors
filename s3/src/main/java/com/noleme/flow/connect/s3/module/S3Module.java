package com.noleme.flow.connect.s3.module;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;
import com.noleme.flow.connect.s3.S3Store;
import com.noleme.flow.connect.s3.slice.S3ListObjects;
import com.noleme.flow.connect.s3.slice.S3MissingCopies;
import com.noleme.flow.connect.s3.slice.S3MoveObjects;
import com.noleme.flow.connect.s3.slice.S3OpenObjects;
import com.noleme.flow.connect.s3.slice.S3SaveObjects;
import com.noleme.flow.connect.s3.slice.S3WriteItemsToObject;
import com.noleme.flow.connect.s3.step.S3CopyObject;
import com.noleme.flow.connect.s3.step.S3DeleteObject;
import com.noleme.flow.connect.s3.step.S3ObjectAt;
import com.noleme.flow.connect.s3.step.S3ObjectNamed;
import com.noleme.flow.connect.s3.step.S3ReadObject;
import com.noleme.flow.connect.s3.step.S3SaveObject;
import com.noleme.flow.connect.s3.step.S3WriteObject;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.List;
import java.util.Optional;

/**
 * Objects of an S3-compatible store.
 */
public record S3Module() implements FlowModule<S3Client>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "s3");
    }

    @Override
    public String description()
    {
        return "Lists, reads and writes objects in Amazon S3, or a compatible store.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M20 6c0 1.7-3.6 3-8 3S4 7.7 4 6s3.6-3 8-3 8 1.3 8 3zM4 6l2.5 13c.3 1.2 2.6 2 5.5 2s5.2-.8 5.5-2L20 6"));
    }

    @Override
    public Class<S3Client> needs()
    {
        return S3Client.class;
    }

    @Override
    public Optional<ConnectionType<S3Client, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("Amazon S3 or a compatible store", S3Store.class, S3Store::open));
    }

    @Override
    public List<NodeType<S3Client, ?>> types()
    {
        return List.of(
            NodeType.of("at", "A fixed location: an object, or a prefix", S3ObjectAt.class),
            NodeType.of("under", "Builds a location from a value, such as a day or a name", S3ObjectNamed.class),
            NodeType.of("list", "Streams the locations of the objects under a prefix", S3ListObjects.class),
            NodeType.of("open", "Streams the objects under a prefix, each with its name and content", S3OpenObjects.class),
            NodeType.of("read", "Opens an object", S3ReadObject.class),
            NodeType.of("write", "Writes bytes as an object", S3WriteObject.class, "bytes", "to"),
            NodeType.of("save", "Saves content as an object, in parts if it is large", S3SaveObject.class, "content", "to"),
            NodeType.of("save-all", "Saves each content as an object, under its name", S3SaveObjects.class),
            NodeType.of("write-lines", "Writes the items of a stream to one object, one per line. Texts and bytes are written as they are, anything else as JSON", S3WriteItemsToObject.class),
            NodeType.of("copy", "Copies an object within the store", S3CopyObject.class, "from", "to"),
            NodeType.of("move", "Moves objects within the store, and gives their new locations", S3MoveObjects.class),
            NodeType.of("delete", "Deletes an object", S3DeleteObject.class),
            NodeType.of("missing", "Keeps the objects that have no copy yet, and gives the location of each copy", S3MissingCopies.class)
        );
    }
}
