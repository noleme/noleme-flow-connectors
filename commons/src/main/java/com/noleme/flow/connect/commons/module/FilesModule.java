package com.noleme.flow.connect.commons.module;

import com.noleme.flow.connect.commons.FilesFolder;
import com.noleme.flow.connect.commons.slice.FilesOpenFolder;
import com.noleme.flow.connect.commons.slice.FilesSaveAll;
import com.noleme.flow.connect.commons.slice.FilesWriteItems;
import com.noleme.flow.connect.commons.step.FilesReadFile;
import com.noleme.flow.connect.commons.step.FilesWriteFile;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;

/**
 * Files of the machine that runs the flows.
 */
public record FilesModule() implements FlowModule<FilesFolder>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "files");
    }

    @Override
    public String description()
    {
        return "Reads and writes files in a folder of the machine that runs the flows.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M3 5h6l2.5 3H21v11H3z"));
    }

    @Override
    public Class<FilesFolder> needs()
    {
        return FilesFolder.class;
    }

    @Override
    public Optional<ConnectionType<FilesFolder, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("A folder on this machine", FilesFolder.class, (folder, _) -> folder));
    }

    @Override
    public List<NodeType<FilesFolder, ?>> types()
    {
        return List.of(
            NodeType.of("open", "Streams the files of the folder, each with its name and content", FilesOpenFolder.class),
            NodeType.of("read", "Opens the file that has the given name", FilesReadFile.class),
            NodeType.of("write", "Writes bytes to a file. The file only appears once it is complete", FilesWriteFile.class, "bytes", "name"),
            NodeType.of("save", "Saves each content as a file, under its name", FilesSaveAll.class),
            NodeType.of("write-lines", "Writes the items of a stream to one file, one per line. Texts and bytes are written as they are, anything else as JSON", FilesWriteItems.class)
        );
    }
}
