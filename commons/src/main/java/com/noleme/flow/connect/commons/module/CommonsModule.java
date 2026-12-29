package com.noleme.flow.connect.commons.module;

import com.noleme.flow.connect.commons.slice.CommonsJsonLines;
import com.noleme.flow.connect.commons.step.CommonsFromJson;
import com.noleme.flow.connect.commons.step.CommonsGunzip;
import com.noleme.flow.connect.commons.step.CommonsGzip;
import com.noleme.flow.connect.commons.step.CommonsJsonValues;
import com.noleme.flow.connect.commons.step.CommonsOpenText;
import com.noleme.flow.connect.commons.step.CommonsParseJson;
import com.noleme.flow.connect.commons.step.CommonsSplitLines;
import com.noleme.flow.connect.commons.step.CommonsToJson;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.settings.None;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;

/**
 * The formats of commons, which need nothing.
 */
public record CommonsModule() implements FlowModule<None>
{
    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "commons");
    }

    @Override
    public String description()
    {
        return "Converts between formats: JSON, lines of text, and gzip.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M9 4H8a2 2 0 0 0-2 2v4l-2 2 2 2v4a2 2 0 0 0 2 2h1M15 4h1a2 2 0 0 1 2 2v4l2 2-2 2v4a2 2 0 0 1-2 2h-1"));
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
            NodeType.of("open-text", "Turns a text into an open file, for the steps that read one, such as a CSV", CommonsOpenText.class),
            NodeType.of("gunzip", "Decompresses gzip", CommonsGunzip.class),
            NodeType.of("gzip", "Compresses with gzip", CommonsGzip.class),
            NodeType.of("parse-json", "Reads a whole content as one JSON value", CommonsParseJson.class),
            NodeType.of("json-values", "Streams the values of a JSON array, or of a text with one value per line, without loading it whole", CommonsJsonValues.class),
            NodeType.of("lines", "Streams the lines of a UTF-8 text", CommonsSplitLines.class),
            NodeType.of("from-json", "Reads a value from its JSON, such as a Kafka record", CommonsFromJson.class),
            NodeType.of("to-json", "Writes a value as JSON", CommonsToJson.class),
            NodeType.of("json-lines", "Writes the items of a list as JSON, one per line. Gives nothing if the list is empty", CommonsJsonLines.class)
        );
    }
}
