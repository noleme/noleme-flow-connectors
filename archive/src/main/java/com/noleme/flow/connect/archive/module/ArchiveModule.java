package com.noleme.flow.connect.archive.module;

import com.noleme.flow.connect.archive.slice.ArchiveUntar;
import com.noleme.flow.connect.archive.slice.ArchiveUnzip;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;

/**
 * What is in archives.
 */
public record ArchiveModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "archive");
    }

    @Override
    public String description()
    {
        return "Reads the files inside zip and tar archives, one after the other.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M3 4h18v4H3zM5 8v12h14V8M10 12h4"));
    }

    @Override
    public Class<None> needs()
    {
        return None.class;
    }

    @Override
    public List<NodeType<None, ?>> types()
    {
        return List.of(
            NodeType.of("unzip", "Streams the files of a zip, each with its name and content", ArchiveUnzip.class),
            NodeType.of("untar", "Streams the files of a tar, each with its name and content. Use `commons.gunzip` first if it is compressed", ArchiveUntar.class)
        );
    }
}
